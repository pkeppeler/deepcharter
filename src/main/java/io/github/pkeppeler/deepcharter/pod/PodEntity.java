package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** A pod: a vehicle with seats and no walkable interior (ADR 0004). Part logic hooks in through tick() and the accessors. */
public class PodEntity extends Entity implements HasCustomInventoryScreen {
    /** The entity event of {@link #feelHotSlab}: one that vanilla gives no meaning on a plain entity. */
    private static final byte HOT_SLAB_EVENT = 101;

    private static final String CHASSIS_KEY = "chassis";
    private static final String HULL_KEY = "hull";
    private static final String FUEL_KEY = "fuel";
    private static final String STRANDED_KEY = "stranded";

    // Not synced: the entity type says which chassis a pod is, and its hitbox comes from the type too (ADR 0027).
    private final Chassis chassis;
    private final PodCargo cargo = new PodCargo();
    // Neither saved nor synced: a loaded pod starts its slab over. Server only.
    private PodDrill.@Nullable Progress drillProgress;
    // Neither saved nor synced: the burning fuse of a blasting charge (PodCharge); a pod that unloads loses it.
    // Server only.
    private PodCharge.@Nullable Fuse fuse;
    // Neither saved nor synced: the degrees a tick the pod is turning by, which A and D set (PodSteering).
    // Server only.
    private float turnRate;
    // Neither saved nor synced: the compass direction a quarter turn in a bore is turning the pod to, and whether A or
    // D was held last tick, so that one press starts one quarter turn (PodSteering). Server only.
    private @Nullable Direction turnTarget;
    private boolean turnKeyHeld;
    // Neither saved nor synced: the pod's last move of its own, its velocity and where it ran from and to
    // (PodCollisions reads it). Server only.
    private PodMovement.@Nullable OwnMove ownMove;
    // Neither saved nor synced: the ticks the pod has stood still with its pilot's hands off the keys, counted only as
    // far as the cue over a shaft needs (PodSpan). Server only.
    private int restTicks;

    public PodEntity(EntityType<? extends PodEntity> type, Level level) {
        super(type, level);
        chassis = PodRegistry.chassisOf(type);
    }

    public Chassis chassis() {
        return chassis;
    }

    public PodCargo cargo() {
        return cargo;
    }

    /** The slab the drill is partway through, or null. Written only by PodDrill. */
    PodDrill.@Nullable Progress drillProgress() {
        return drillProgress;
    }

    void setDrillProgress(PodDrill.@Nullable Progress progress) {
        drillProgress = progress;
    }

    /** The degrees a tick the pod is turning by. Written only by PodSteering. */
    float turnRate() {
        return turnRate;
    }

    void setTurnRate(float turnRate) {
        this.turnRate = turnRate;
    }

    /** The compass direction a quarter turn in a bore is under way to, or null. Written only by PodSteering. */
    @Nullable
    Direction turnTarget() {
        return turnTarget;
    }

    void setTurnTarget(@Nullable Direction turnTarget) {
        this.turnTarget = turnTarget;
    }

    /** Whether A or D was held on the last tick. Written only by PodSteering. */
    boolean turnKeyHeld() {
        return turnKeyHeld;
    }

    void setTurnKeyHeld(boolean turnKeyHeld) {
        this.turnKeyHeld = turnKeyHeld;
    }

    /** The pod's last move of its own, or null before its first. Set only by PodMovement. */
    PodMovement.@Nullable OwnMove ownMove() {
        return ownMove;
    }

    void setOwnMove(PodMovement.OwnMove ownMove) {
        this.ownMove = ownMove;
    }

    /** The ticks at rest the cue over a shaft counts. Written only by PodSpan. */
    int restTicks() {
        return restTicks;
    }

    void setRestTicks(int restTicks) {
        this.restTicks = restTicks;
    }

    /** The blasting charge this pod has set and that is still burning, or null. Written only by PodCharge. */
    PodCharge.@Nullable Fuse fuse() {
        return fuse;
    }

    void setFuse(PodCharge.@Nullable Fuse fuse) {
        this.fuse = fuse;
    }

    /** Hull points left. At most {@link #maxHull} after any change here; a pod loaded with more keeps it until the next change. */
    public float hull() {
        return entityData.get(PodData.HULL);
    }

    /** The most hull the pod can have, from its stats. */
    public float maxHull() {
        return PodStats.of(this).maxHull();
    }

    /** Sets the hull, held between 0 and {@link #maxHull}. A NaN is a bug in the caller, so it throws. */
    public void setHull(float hull) {
        if (Float.isNaN(hull)) {
            throw new IllegalArgumentException("pod hull must be a number");
        }
        float before = hull();
        float clamped = Math.max(0f, Math.min(hull, maxHull()));
        entityData.set(PodData.HULL, clamped);
        if (before > 0f && clamped <= 0f && !level().isClientSide()) {
            PodEvents.HULL_DEPLETED.invoker().onHullDepleted(this);
        }
    }

    /** Takes {@code damage} (not negative) off the hull; reaching 0 fires {@link PodEvents#HULL_DEPLETED}. */
    public void damageHull(float damage) {
        if (!(damage >= 0f)) {
            throw new IllegalArgumentException("pod hull damage must be a number, not negative, got " + damage);
        }
        setHull(hull() - damage);
    }

    /** Slag brick the heat shield can still burn; kept by the shield on the server, synced for the HUD. */
    public int glazeBricks() {
        return entityData.get(PodData.GLAZE_BRICKS);
    }

    public void setGlazeBricks(int glazeBricks) {
        entityData.set(PodData.GLAZE_BRICKS, glazeBricks);
    }

    // Not saved: a count of what the crew has seen.
    private int hotSlabs;

    /** True while lava is burning the hull (set each tick by LavaHazard); the HUD shows it. Not saved: a loaded pod starts cool. */
    public boolean hullBurning() {
        return entityData.get(PodData.HULL_BURNING);
    }

    public void setHullBurning(boolean hullBurning) {
        entityData.set(PodData.HULL_BURNING, hullBurning);
    }

    /**
     * The slabs of hot rock that took hull from the pod since it was loaded, on either side: the heat gauge jumps
     * at each.
     */
    public int hotSlabs() {
        return hotSlabs;
    }

    /** A slab of hot rock has taken hull: whoever sees the pod is told, once a slab. Server only. */
    void feelHotSlab() {
        hotSlabs++;
        level().broadcastEntityEvent(this, HOT_SLAB_EVENT);
    }

    @Override
    public void handleEntityEvent(byte event) {
        if (event == HOT_SLAB_EVENT) {
            hotSlabs++;
        } else {
            super.handleEntityEvent(event);
        }
    }

    public float fuel() {
        return entityData.get(PodData.FUEL);
    }

    public void setFuel(float fuel) {
        entityData.set(PodData.FUEL, fuel);
    }

    public boolean stranded() {
        return entityData.get(PodData.STRANDED);
    }

    public void setStranded(boolean stranded) {
        entityData.set(PodData.STRANDED, stranded);
    }

    public int cargoUsed() {
        return entityData.get(PodData.CARGO_USED);
    }

    public void setCargoUsed(int cargoUsed) {
        entityData.set(PodData.CARGO_USED, cargoUsed);
    }

    public float cargoMass() {
        return entityData.get(PodData.CARGO_MASS);
    }

    public void setCargoMass(float cargoMass) {
        entityData.set(PodData.CARGO_MASS, cargoMass);
    }

    public boolean flying() {
        return entityData.get(PodData.FLYING);
    }

    public void setFlying(boolean flying) {
        entityData.set(PodData.FLYING, flying);
    }

    /** Whether the pilot holds the rotor and the load keeps the pod from climbing ({@link PodData#STRAINING}). */
    public boolean straining() {
        return entityData.get(PodData.STRAINING);
    }

    public void setStraining(boolean straining) {
        entityData.set(PodData.STRAINING, straining);
    }

    /** How far the pod has pushed into crust, in percent, 0 for none ({@link PodCrustPush}). Either side. */
    public int pushing() {
        return entityData.get(PodData.PUSHING);
    }

    void setPushing(int percent) {
        entityData.set(PodData.PUSHING, percent);
    }

    public boolean drilling() {
        return entityData.get(PodData.DRILLING);
    }

    public void setDrilling(boolean drilling) {
        entityData.set(PodData.DRILLING, drilling);
    }

    public Direction drillDirection() {
        return entityData.get(PodData.DRILL_DIRECTION);
    }

    public void setDrillDirection(Direction direction) {
        entityData.set(PodData.DRILL_DIRECTION, direction);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        PodData.defineAll(builder);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        // The entity type decides the chassis, so the saved id is only a cross-check: a different, unknown or missing
        // one never fails the load.
        String saved = input.read(CHASSIS_KEY, Codec.STRING).orElse("(none)");
        if (!saved.equals(chassis.id())) {
            DeepCharter.LOGGER.error(
                    "Pod {} was saved as the chassis {} but is a {}: it keeps the type's chassis",
                    getUUID(),
                    saved,
                    chassis.id());
        }
        // Not setHull: loading a pod that has no hull left is not the hull running out.
        float hull = required(input, HULL_KEY, Codec.FLOAT);
        if (!Float.isFinite(hull) || hull < 0f) {
            DeepCharter.LOGGER.error(
                    "Pod {} was saved with hull {}, which is not a hull: it loads with none", getUUID(), hull);
            hull = 0f;
        }
        entityData.set(PodData.HULL, hull);
        setFuel(required(input, FUEL_KEY, Codec.FLOAT));
        // A pod saved with fuel and the mark was stuck (#2280): it loads free.
        setStranded(required(input, STRANDED_KEY, Codec.BOOL) && !(fuel() > 0f));
        // Flying, drilling and the drill direction are transient: a loaded pod starts idle.
        setFlying(false);
        setStraining(false);
        setDrilling(false);
        setDrillDirection(Direction.DOWN);
        cargo.load(input, this);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.putString(CHASSIS_KEY, chassis.id());
        output.putFloat(HULL_KEY, hull());
        output.putFloat(FUEL_KEY, fuel());
        output.putBoolean(STRANDED_KEY, stranded());
        cargo.save(output);
    }

    /** A missing or undecodable value fails the load rather than quietly becoming a default. */
    private static <T> T required(ValueInput input, String key, Codec<T> codec) {
        return input.read(key, codec)
                .orElseThrow(() -> new IllegalStateException("saved pod has no valid '" + key + "'"));
    }

    @Override
    public void tick() {
        super.tick();
        // Everything a pod does on its own is the server's: clients only see the result.
        if (level().isClientSide()) {
            return;
        }
        // One snapshot of the stats for the whole tick, so the three parts agree on what the pod is.
        PodStats stats = PodStats.of(this);
        // Movement first so drilling sees the new position; fuel last so it sees what the pod did.
        PodMovement.tick(this, stats);
        PodDrill.tick(this, stats);
        PodFuel.tick(this, stats);
        PodCharge.tick(this);
        PodEvents.AFTER_TICK.invoker().afterTick(this);
    }

    /**
     * No current moves a pod that flies on its own power with somebody at its controls (ADR 0331): vanilla's push, in
     * water that falls down a shaft, is a fifth of what a laden rotor lifts, and no gauge counts it.
     */
    @Override
    public boolean isPushedByFluid() {
        return getControllingPassenger() == null || !PodEvents.isPowered(this);
    }

    /** The downward pull this pod feels from {@code gravity}: none when {@link #isNoGravity()}, so movement and towing agree. */
    public double gravityPull(double gravity) {
        return isNoGravity() ? 0 : gravity;
    }

    @Override
    public @Nullable LivingEntity getControllingPassenger() {
        return PodSeats.atTheControls(this) instanceof Player player ? player : null;
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float damageMultiplier, DamageSource source) {
        HardLanding.onLanding(this, damageMultiplier);
        return false;
    }

    /** The client's copy glides to each move the server sends, and rides out a late server (ADR 0074, ADR 0082). Runs from the entity's constructor: it reads no field. */
    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return PodGlide.create(this);
    }

    /** The server moves the pod from the pilot's input (PodMovement); the default would trust a player pilot's client. */
    @Override
    public boolean isClientAuthoritative() {
        return false;
    }

    /** The pilot's own client must follow the server's pod too, not simulate it (the default trusts the local pilot). */
    @Override
    protected boolean isLocalClientAuthoritative() {
        return false;
    }

    /**
     * The inventory key aboard, as for a horse or a chest boat: vanilla's client sends the open-inventory command when
     * the rider sits in a {@link HasCustomInventoryScreen}, and the server calls this. {@link PodMenu#open} decides,
     * and says why when it refuses.
     */
    @Override
    public void openCustomInventoryScreen(Player player) {
        if (player instanceof ServerPlayer server) {
            // action-bar: deepcharter.pod.screen.refusal.gone deepcharter.pod.screen.refusal.not_yours
            PodMenu.open(server, this).ifPresent(server::sendOverlayMessage);
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        // A rider's own crosshair is on the pod round them: with a seat free, boarding it again would swallow the click
        // that fires a charge or uses any other item (#923).
        if (player.getVehicle() == this || player.isSecondaryUseActive() || !canAddPassenger(player)) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!player.startRiding(this)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server) {
            PodEvents.BOARDED.invoker().onBoarded(this, server);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        // Only the server asks the listeners: the client guesses, and the server settles it.
        return getPassengers().size() < chassis.seats()
                && (level().isClientSide() || PodEvents.canMount(this, passenger));
    }

    /** A rider sits where its seat is, which after a swap is not its place in the passenger list (ADR 0260). */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return PodSeat.find(this, passenger)
                .map(seat -> dimensions.attachments().getClamped(EntityAttachment.PASSENGER, seat.ordinal(), getYRot()))
                .orElseGet(() -> super.getPassengerAttachmentPoint(passenger, dimensions, scale));
    }

    /** A seat that would put its rider's eyes in rock gives way: the eyes stop at the rock ({@link PodHeadroom}). */
    @Override
    public Vec3 getPassengerRidingPosition(Entity passenger) {
        return PodHeadroom.ridingPosition(this, passenger, super.getPassengerRidingPosition(passenger));
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 beside = PodDismount.beside(this, passenger);
        return beside != null ? beside : super.getDismountLocationForPassenger(passenger);
    }

    @Override
    protected boolean couldAcceptPassenger() {
        return getPassengers().size() < chassis.seats();
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return false;
    }
}
