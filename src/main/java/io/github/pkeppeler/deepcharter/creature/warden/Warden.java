package io.github.pkeppeler.deepcharter.creature.warden;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * A warden of Checkpoint (#930, CREATURES section 5): a recording that refuses whoever comes and then waves them
 * through. A presence: it never acts, nothing harms it, nothing collides with it, and a click goes through it. It
 * stands at its post and only turns. {@link Wardens} puts it there; it is not saved.
 */
public final class Warden extends Entity {
    /** What its arm does. The order is on the wire: add at the end only. */
    public enum Gesture {
        RESTS,
        /** The palm is up. */
        REFUSES,
        /** The arm sweeps to the gate. */
        WAVES
    }

    private static final EntityDataAccessor<Integer> GESTURE =
            SynchedEntityData.defineId(Warden.class, EntityDataSerializers.INT);

    /** Ticks between two puffs of the dust that shows it until it has a body. */
    private static final int DUST_TICKS = 4;

    private static final double SHOULDER = 2.2;
    private static final DustParticleOptions COAT = new DustParticleOptions(0x7A5A30, 1.6f);
    private static final DustParticleOptions PALM = new DustParticleOptions(0xFFC060, 1.2f);

    /** The way to the gate, by which it waves; at rest it looks the other way, to whoever comes. */
    private float gateYaw;

    private int since;
    /** Whom it has refused since they came near. */
    private final Set<UUID> refused = new HashSet<>();

    public Warden(EntityType<? extends Warden> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    /** Loads the class so that the data id is assigned at startup, the same way on both sides. */
    public static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(GESTURE, Gesture.RESTS.ordinal());
    }

    /** Stands it at {@code at}, with the gate toward {@code gateYaw}. */
    void post(Vec3 at, float gateYaw) {
        this.gateYaw = gateYaw;
        setPos(at);
        setYRot(Mth.wrapDegrees(gateYaw + 180));
    }

    public Gesture gesture() {
        return Gesture.values()[Mth.clamp(entityData.get(GESTURE), 0, Gesture.values().length - 1)];
    }

    private void turn(Gesture next) {
        entityData.set(GESTURE, next.ordinal());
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
                if (since >= tuning.refuseTicks()) {
                    turn(Gesture.WAVES);
                }
            }
            case WAVES -> {
                if (since >= tuning.waveTicks()) {
                    turn(Gesture.RESTS);
                }
            }
        }
        if (tickCount % DUST_TICKS == 0) {
            dust(level);
        }
    }

    /** Refuses everybody who has come into its sight and reach since it last did, all at once. */
    private void halt(List<ServerPlayer> near) {
        double reach = WardenTuning.DEFAULT.haltBlocks();
        boolean comes = false;
        for (ServerPlayer person : near) {
            comes |= person.distanceToSqr(this) <= reach * reach
                    && person.hasLineOfSight(this)
                    && refused.add(person.getUUID());
        }
        if (comes) {
            turn(Gesture.REFUSES);
        }
    }

    private void face(Optional<ServerPlayer> person) {
        Optional<Vec3> to = person.map(watched -> watched.getEyePosition().subtract(getEyePosition()));
        float yaw = to.map(way -> (float) (Mth.atan2(-way.x, way.z) * Mth.RAD_TO_DEG))
                .orElse(Mth.wrapDegrees(gateYaw + 180));
        float pitch = to.map(way -> (float) (Mth.atan2(-way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG))
                .orElse(0f);
        float most = WardenTuning.DEFAULT.turnDegrees();
        setYRot(Mth.approachDegrees(getYRot(), yaw, most));
        setXRot(Mth.approachDegrees(getXRot(), pitch, most));
    }

    private void dust(ServerLevel level) {
        level.sendParticles(COAT, getX(), getY() + getBbHeight() / 2, getZ(), 8, 0.15, getBbHeight() / 4, 0.15, 0);
        Vec3 arm = Vec3.directionFromRotation(
                0,
                switch (gesture()) {
                    case RESTS, REFUSES -> getYRot();
                    case WAVES -> gateYaw;
                });
        if (gesture() != Gesture.RESTS) {
            Vec3 palm = position().add(arm.scale(0.9)).add(0, SHOULDER, 0);
            level.sendParticles(PALM, palm.x, palm.y, palm.z, 4, 0.08, 0.12, 0.08, 0);
        }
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
