package io.github.pkeppeler.deepcharter.creature.warden;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LinearInterpolationHandler;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A warden of Checkpoint (#930, CREATURES section 5): a recording that refuses whoever comes and then waves them
 * through. A presence: it never acts, nothing harms it, nothing collides with it, and a click goes through it. It
 * stands at its post and only turns. {@link Wardens} puts it there; it is not saved.
 *
 * <p>The first time for a charter its palm stays up for as long as Checkpoint's recording is on the screen, counted
 * from when that is sent. The server does not learn when a client shows it: one that holds messages back, for a
 * warning, an open screen or another message, shows it after the wave. That costs nobody anything.
 */
public final class Warden extends Entity {
    /** What its arm does. The order is on the wire: add at the end only. */
    public enum Gesture {
        RESTS,
        /** The palm is up. */
        REFUSES,
        /** It has turned to the gate, and its arm sweeps that way. */
        WAVES
    }

    private static final EntityDataAccessor<Integer> GESTURE =
            SynchedEntityData.defineId(Warden.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LEFT_ARM =
            SynchedEntityData.defineId(Warden.class, EntityDataSerializers.BOOLEAN);

    /** Heard where it refuses, 16 blocks off, and a little farther. */
    private static final float VOLUME = 1.5f;
    /** Blocks within which all the posts of its hall are. */
    private static final double HALL = 24;

    /** The way to the gate, by which it waves; at rest it looks the other way, to whoever comes. */
    private float gateYaw;

    private int since;
    /** The game time at which the recording is over that plays to a crew the first time. */
    private long playsUntil;
    /** Whom it has refused since they came near. */
    private final Set<UUID> refused = new HashSet<>();

    public Warden(EntityType<? extends Warden> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    /** On a client its turns are smooth between two packets. */
    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return LinearInterpolationHandler.create(this);
    }

    /** Loads the class so that the data id is assigned at startup, the same way on both sides. */
    public static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(GESTURE, Gesture.RESTS.ordinal());
        builder.define(LEFT_ARM, false);
    }

    /** Stands it at {@code at}, with the gate toward {@code gateYaw}. */
    void post(Vec3 at, float gateYaw, boolean leftArm) {
        entityData.set(LEFT_ARM, leftArm);
        this.gateYaw = gateYaw;
        setPos(at);
        setYRot(Mth.wrapDegrees(gateYaw + 180));
    }

    public Gesture gesture() {
        return Gesture.values()[Mth.clamp(entityData.get(GESTURE), 0, Gesture.values().length - 1)];
    }

    /** Whether its arm is on its left. Both sides. */
    public boolean isLeftArmed() {
        return entityData.get(LEFT_ARM);
    }

    private void turn(Gesture next) {
        entityData.set(GESTURE, next.ordinal());
        switch (next) {
            case RESTS -> {}
            case REFUSES ->
                level().playSound(
                                null,
                                getX(),
                                getEyeY(),
                                getZ(),
                                DeepSound.CREATURE_WARDEN_REFUSE.event(),
                                SoundSource.NEUTRAL,
                                VOLUME,
                                1f);
            case WAVES ->
                level().playSound(
                                null,
                                getX(),
                                getEyeY(),
                                getZ(),
                                DeepSound.CREATURE_WARDEN_WAVE.event(),
                                SoundSource.NEUTRAL,
                                VOLUME,
                                1f);
        }
        since = 0;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        WardenTuning tuning = WardenTuning.DEFAULT;
        List<ServerPlayer> near = level.players().stream()
                .filter(person -> person.isAlive()
                        && !person.isSpectator()
                        && person.distanceToSqr(this) <= tuning.watchBlocks() * tuning.watchBlocks())
                .toList();
        // Whoever goes and comes again is refused again.
        refused.removeIf(
                id -> near.stream().noneMatch(person -> person.getUUID().equals(id)));
        face(near.stream().min(Comparator.comparingDouble(this::distanceToSqr)));
        since++;
        switch (gesture()) {
            case RESTS -> halt(near);
            case REFUSES -> {
                if (since >= tuning.refuseTicks() && level.getGameTime() >= playsUntil) {
                    turn(Gesture.WAVES);
                }
            }
            case WAVES -> {
                if (since >= tuning.waveTicks()) {
                    turn(Gesture.RESTS);
                }
            }
        }
    }

    /** Whether nothing that is not glass stands between them, as the booths' windows are. */
    private boolean isSeenBy(ServerPlayer person) {
        return level().isBlockInLine(new ClipBlockStateContext(
                                person.getEyePosition(), getEyePosition(), BlockState::canOcclude))
                        .getType()
                == HitResult.Type.MISS;
    }

    /** The recording has begun: each warden of the hall that refuses keeps its palm up until it is over. */
    private void plays(ServerLevel level) {
        long until = level.getGameTime() + WardenTuning.DEFAULT.recordingTicks();
        // entity-query: the other posts of its own hall, which tick with it
        level.getEntities(CreatureRegistry.WARDEN, getBoundingBox().inflate(HALL), Warden::isAlive)
                .forEach(warden -> warden.playsUntil = until);
    }

    /** Refuses everybody who has come into its sight and reach since it last did, all at once. */
    private void halt(List<ServerPlayer> near) {
        double reach = WardenTuning.DEFAULT.haltBlocks();
        boolean comes = false;
        for (ServerPlayer person : near) {
            if (person.distanceToSqr(this) <= reach * reach && isSeenBy(person) && refused.add(person.getUUID())) {
                comes = true;
                if (TransmissionTriggers.onHalted(person.level().getServer(), person)) {
                    plays(person.level());
                }
            }
        }
        if (comes) {
            turn(Gesture.REFUSES);
        }
    }

    /** Turns it to {@code person}; as it waves it turns to the gate, and with nobody there away from it. */
    private void face(Optional<ServerPlayer> person) {
        boolean waves = gesture() == Gesture.WAVES;
        Optional<Vec3> to = person.filter(watched -> !waves)
                .map(watched -> watched.getEyePosition().subtract(getEyePosition()));
        float yaw = to.map(way -> (float) (Mth.atan2(-way.x, way.z) * Mth.RAD_TO_DEG))
                .orElse(Mth.wrapDegrees(waves ? gateYaw : gateYaw + 180));
        float pitch = to.map(way -> (float) (Mth.atan2(-way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG))
                .orElse(0f);
        float most = WardenTuning.DEFAULT.turnDegrees();
        setYRot(Mth.approachDegrees(getYRot(), yaw, most));
        setXRot(Mth.approachDegrees(getXRot(), pitch, most));
    }

    /** A recording: nothing harms it. A command still clears it away. */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {}

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {}
}
