package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * What a client draws of the Great Listener (#929, ADR 0313): a mark in the middle of its lair, which nothing can touch
 * or harm and which is never saved. It decides nothing: {@link GreatListenerBodies} puts it there, tells it what to
 * show, and puts another there when it is gone.
 */
public final class GreatListenerBody extends Entity {
    /**
     * Blocks from the lair's floor to this. The game leaves out an entity whose own 16 blocks have not been built yet,
     * so it is in the open air that all of the hall sees.
     */
    public static final int UP = 16;

    private static final int VERSION = 1;
    /** The world row of the rock that it hangs from. */
    private static final EntityDataAccessor<Integer> ROOF =
            SynchedEntityData.defineId(GreatListenerBody.class, EntityDataSerializers.INT);

    private static final AttachmentType<Versioned<GreatListenerPose>> POSE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener_pose"),
            builder -> builder.initializer(() -> Versioned.of(GreatListenerPose.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, GreatListenerPose.STREAM), AttachmentSyncPredicate.all()));

    /** How it moves from one pose to the next. Client only. */
    private final GreatListenerMotion motion = new GreatListenerMotion();

    public GreatListenerBody(EntityType<? extends GreatListenerBody> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    /** Loads the class, which registers its attachment. */
    public static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ROOF, 0);
    }

    void hangFrom(int roof) {
        entityData.set(ROOF, roof);
    }

    public int roof() {
        return entityData.get(ROOF);
    }

    void show(GreatListenerPose pose) {
        if (!pose.equals(pose())) {
            setAttached(POSE, Versioned.of(pose));
        }
    }

    public GreatListenerPose pose() {
        return Versioned.readable(this, POSE).orElse(GreatListenerPose.NONE);
    }

    /** The middle of the lair's floor. */
    public Vec3 middle() {
        return position().subtract(0, UP, 0);
    }

    public GreatListenerMotion motion() {
        return motion;
    }

    /** It stands where it was put. */
    @Override
    public void tick() {
        if (level().isClientSide()) {
            motion.tick(pose(), middle(), roof(), (double) level().getGameTime());
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return false;
    }

    /** It is as large as its hall, whatever its box says: it is drawn for as far as it is sent. */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    /** Never saved (its type is {@code noSave}), so there is nothing to version. */
    @Override
    protected void readAdditionalSaveData(ValueInput input) {}

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {}
}
