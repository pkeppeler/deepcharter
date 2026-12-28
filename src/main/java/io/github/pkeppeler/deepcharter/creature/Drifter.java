package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A Drifter (#973, CREATURES.md section 5): a pod-sized spore bladder that drifts toward what is loud ({@link
 * Drifters}) and bursts into gas ({@link SporeClouds}) on touch or when a pod drills beside it, but only once it has
 * swelled for {@link DrifterTuning#armTicks()}, so there is always a tell. A hit that pops it raises the alarm of its
 * zone ({@link DrifterAlarm}); a burst of its own raises nothing. It is in the sonar's cave tag, so a ping reads it as
 * empty cave, and the passive listener hears it while it drifts at its drawn speed (#1028). It is not saved.
 *
 * <p><b>The swell</b> (#1212) is one count on the server ({@link #SWELL}), synced as it moves, so everyone near sees it
 * at the same stage, also one who comes near half way through. It starts when the drifter hears a noise and something
 * that would set it off is as near as it drifts in that time. It holds while the drifter hears nothing, and sinks back
 * once the drifter is no longer drawn. It belongs to the drifter, not to the one it swells at, so whoever comes to a
 * swollen one has {@link DrifterTuning#noticeTicks()} before it bursts on them; a blow that does not kill, a push or a
 * target that gets away changes nothing. An unloaded drifter is gone, swollen or not.
 *
 * <p><b>The burst</b> lets the gas out once, at its first tick. What is left is a husk for {@link
 * DrifterTuning#huskTicks()}, in which the client draws the body tearing: it does not think, move, hear or count, and
 * nothing can touch, hit or be stopped by it.
 */
public final class Drifter extends Mob {
    /** Whether the drifter is drawn to a noise now. Synced, for the client's pulse. */
    private static final EntityDataAccessor<Boolean> DRAWN =
            SynchedEntityData.defineId(Drifter.class, EntityDataSerializers.BOOLEAN);
    /**
     * Which of the three forms it is drawn as ({@link DrifterVariant#ordinal()}). Synced, so every client draws the
     * same one.
     */
    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Drifter.class, EntityDataSerializers.INT);
    /** Ticks it has swelled: 0 at rest, {@link DrifterTuning#armTicks()} when a touch bursts it. */
    private static final EntityDataAccessor<Integer> SWELL =
            SynchedEntityData.defineId(Drifter.class, EntityDataSerializers.INT);
    /** Ticks since it burst, from 1; 0 for one that has not. */
    private static final EntityDataAccessor<Integer> BURST =
            SynchedEntityData.defineId(Drifter.class, EntityDataSerializers.INT);
    /** Whether a swell of it would grow: it hears a noise, and none goes back. Synced, for the light of a held one. */
    private static final EntityDataAccessor<Boolean> LIVE =
            SynchedEntityData.defineId(Drifter.class, EntityDataSerializers.BOOLEAN);
    /** How much of the gap between its drift and the one it wants it closes each tick: it eases into a turn, it does not snap. */
    private static final double EASE = 0.1;
    /**
     * How a form with a front turns: the share of the angle left that it wants to turn in a tick, and how much of the
     * gap to that its turning closes each tick. It starts and ends softly, and does not swing past.
     */
    private static final float TURN = 0.06f;

    private static final float TURN_EASE = 0.25f;
    /** Closer to what it turns to than this, seen from above, it keeps the way it faces. */
    private static final double TURN_MIN_BLOCKS = 0.5;
    /** Ticks between two new wander headings. */
    private static final int WANDER_TICKS = 100;
    /** Flecks of spore a burst shakes out, and what a hiss shows. */
    private static final int BURST_FLECKS = 60;

    private static final int HISS_FLECKS = 3;
    /** How far a hiss carries, as the sound's volume: 1 is 16 blocks, and a drawn drifter hisses louder. */
    private static final float HISS_VOLUME = 0.8f;

    private static final float HISS_VOLUME_DRAWN = 1.6f;
    /** Ticks between two hisses of one that swells, so that whoever comes near hears it within a second. */
    private static final int SWELL_HISS_TICKS = 20;
    /** The hiss of a swell rises from this pitch, by as much as the second when it is full. */
    private static final float SWELL_PITCH = 0.7f;

    private static final float SWELL_PITCH_RISE = 0.7f;
    /** The hiss of a swell that is held or goes back: softer than any of its other ones. */
    private static final float HISS_VOLUME_HELD = 0.5f;
    /** How much of the way from flickering to steady, or back, the client's light goes in a tick. */
    private static final float STEADY_STEP = 0.2f;
    /** How far below its height over the ground a drifter sinks before it rises again, in blocks. */
    private static final double HANG_SLACK = 0.15;

    /** Where it drifts now, blocks a tick: the field is the intent, the entity's own movement is only what the game does with it. */
    private Vec3 drift = Vec3.ZERO;
    /** Degrees it turns this tick, for a form with a front. Server only. */
    private float turning;
    /** The place of the last noise it heard, null when it has heard none. Server only. */
    private @Nullable Vec3 memory;
    /** The game time of the last noise it heard. */
    private long lastHeard = Long.MIN_VALUE / 2;
    /** Whether its swell goes back: it was no longer drawn, and swells again only from nothing. Server only. */
    private boolean sinking;
    /** Whether the person it is drawn to has been told that it comes. */
    private boolean cued;
    /** Ticks to the next hiss. */
    private int hissIn;
    /** The way it wanders when nothing is loud, and ticks to the next one. */
    private Vec3 wander = Vec3.ZERO;

    private int wanderIn;
    /** {@link #SWELL} and {@link #BURST} at this tick and the last, for a smooth frame between them. Client only. */
    private int swellNow;

    private int swellBefore;
    private int burstNow;
    private int burstBefore;
    /** How steady its light is, from 0 to 1, at this tick and the last. Client only. */
    private float steadyNow;

    private float steadyBefore;
    /**
     * Who is near enough for it to swell at, and for how many ticks they have been: a newcomer to a full one gets
     * {@link DrifterTuning#noticeTicks} before it bursts on them. Server only.
     */
    private Map<UUID, Integer> near = Map.of();
    /** Whether the one whose noise draws it has been told what its swell means. Server only. */
    private boolean swellTold;

    public Drifter(EntityType<? extends Drifter> type, Level level) {
        super(type, level);
        refreshDimensions();
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, DrifterTuning.DEFAULT.maxHealth());
    }

    /** Loads the class so that the data id is assigned at startup, the same way on both sides. */
    static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DRAWN, false);
        builder.define(VARIANT, DrifterVariant.JELLYFISH.ordinal());
        builder.define(SWELL, 0);
        builder.define(BURST, 0);
        builder.define(LIVE, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (VARIANT.equals(accessor)) {
            refreshDimensions();
        } else if (BURST.equals(accessor)) {
            blocksBuilding = !hasBurst();
        }
        if (level().isClientSide() && tickCount == 0) {
            // As it comes into view, half swollen or not, it is drawn at the stage it is at, with nothing to catch up.
            swellNow = swellBefore = swellTicks();
            burstNow = burstBefore = entityData.get(BURST);
            steadyNow = steadyBefore = entityData.get(LIVE) ? 0f : 1f;
        }
    }

    /** The box of its form, not the entity type's, which is the room any form needs. */
    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        DrifterTuning.Body body = body();
        return EntityDimensions.scalable((float) body.width(), (float) body.height());
    }

    private DrifterTuning.Body body() {
        return DrifterTuning.DEFAULT.body(variant());
    }

    /** Makes it drawn to {@code place} as it appears, so a drifter the spawner places comes to the drill. */
    void hunt(Vec3 place) {
        memory = place;
        lastHeard = level().getGameTime();
    }

    /** The form it is drawn as; a drifter made by {@code /summon} is a jellyfish. */
    public DrifterVariant variant() {
        return DrifterVariant.byOrdinal(entityData.get(VARIANT));
    }

    /** Makes it a {@code variant}, as it appears. */
    public void setVariant(DrifterVariant variant) {
        entityData.set(VARIANT, variant.ordinal());
    }

    /** Whether the drifter is drawn to a noise now. */
    public boolean isDrawn() {
        return entityData.get(DRAWN);
    }

    /** How far it has swelled, from 0 to 1, between the client's last two ticks. Client only. */
    public float swell(float partialTick) {
        return Mth.lerp(partialTick, swellBefore, swellNow) / DrifterTuning.DEFAULT.armTicks();
    }

    /** Ticks since it burst, between the client's last two ticks; 0 for one that has not. Client only. */
    public float burstAge(float partialTick) {
        return Mth.lerp(partialTick, burstBefore, burstNow);
    }

    /** How steady the light of its swell is, from 0 while it grows to 1 once it is held. Client only. */
    public float steady(float partialTick) {
        return Mth.lerp(partialTick, steadyBefore, steadyNow);
    }

    /** Ticks it has swelled, of the {@link DrifterTuning#armTicks()} it takes; both sides. */
    public int swellTicks() {
        return entityData.get(SWELL);
    }

    /** Whether it has swelled and does not go on: it hears nothing, or its swell goes back whatever it hears. */
    public boolean isHeld() {
        return swellTicks() > 0 && !entityData.get(LIVE);
    }

    /** Whether it has burst, and only its torn body is left. */
    public boolean hasBurst() {
        return entityData.get(BURST) > 0;
    }

    @Override
    public void tick() {
        if (level().isClientSide()) {
            swellBefore = swellNow;
            swellNow = swellTicks();
            burstBefore = burstNow;
            burstNow = entityData.get(BURST);
            steadyBefore = steadyNow;
            steadyNow = Mth.approach(steadyNow, entityData.get(LIVE) ? 0f : 1f, STEADY_STEP);
        }
        if (!hasBurst()) {
            super.tick();
        } else if (!level().isClientSide()) {
            int age = entityData.get(BURST);
            if (age >= DrifterTuning.DEFAULT.huskTicks()) {
                discard();
            } else {
                entityData.set(BURST, age + 1);
            }
        }
    }

    /** Drifts toward the noise it hears, or on; bursts when it is swollen and touched. */
    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        // Peaceful removes monsters: one the mod placed before the difficulty was lowered goes too.
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            discard();
            return;
        }
        DrifterTuning tuning = DrifterTuning.DEFAULT;
        double sense =
                DrifterAlarm.isRinging(level, getBlockY()) ? tuning.alarm().senseMult() : 1.0;
        Optional<Drifters.Noise> heard = Drifters.heardBy(level, position(), sense);
        if (heard.isPresent()) {
            memory = heard.get().pos();
            lastHeard = level.getGameTime();
            if (!cued) {
                cued = warn(level, heard.get());
            }
        }
        boolean drawn = memory != null && level.getGameTime() - lastHeard <= tuning.calmTicks();
        if (drawn != isDrawn()) {
            entityData.set(DRAWN, drawn);
        }
        steer(level, drawn, tuning);
        swell(level, heard, drawn, tuning);
        entityData.set(LIVE, heard.isPresent() && !sinking);
        if (heard.isPresent() && swellTicks() >= tuning.armTicks() && setOff(level, heard.get(), tuning)) {
            pop(level, false);
            return;
        }
        hiss(level, drawn, tuning);
    }

    /**
     * Moves the swell by a tick. It counts only the ticks a noise is heard: a drifter that has just lost its noise is
     * on its way past, and bursts at nothing.
     */
    private void swell(ServerLevel level, Optional<Drifters.Noise> heard, boolean drawn, DrifterTuning tuning) {
        Map<UUID, Integer> were = near;
        near = Drifters.within(level, this, tuning.swellBlocks()).stream()
                .collect(Collectors.toMap(Entity::getUUID, one -> were.getOrDefault(one.getUUID(), 0) + 1));
        int swell = swellTicks();
        sinking = swell > 0 && (sinking || !drawn);
        if (sinking) {
            entityData.set(SWELL, Math.max(0, swell - tuning.sinkPerTick()));
        } else if (heard.isPresent()
                && swell < tuning.armTicks()
                && (swell > 0 || !near.isEmpty() || atMachine(heard.get(), tuning.swellBlocks(), tuning))) {
            entityData.set(SWELL, swell + 1);
            if (swell == 0) {
                hissIn = 0;
                tellOfTheSwell(level, heard.get());
            }
        }
    }

    /** Tells the one whose noise draws it what the swell means and how to end it, once for this drifter. */
    private void tellOfTheSwell(ServerLevel level, Drifters.Noise noise) {
        if (!swellTold && level.getPlayerByUUID(noise.listener()) instanceof ServerPlayer person) {
            swellTold = true;
            // action-bar: creature.deepcharter.swell_pod creature.deepcharter.swell_foot
            // action-bar: creature.deepcharter.swell_outpost creature.deepcharter.swell_burst
            person.sendOverlayMessage(Component.translatable(
                    switch (noise.kind()) {
                        case DRILL -> "creature.deepcharter.swell_pod";
                        case STEPS -> "creature.deepcharter.swell_foot";
                        case MACHINE -> "creature.deepcharter.swell_outpost";
                        case BURST -> "creature.deepcharter.swell_burst";
                    }));
        }
    }

    /**
     * Whether something sets it off now: someone it touches who has had their notice, or the machine it was drawn to.
     */
    private boolean setOff(ServerLevel level, Drifters.Noise noise, DrifterTuning tuning) {
        return Drifters.within(level, this, 0).stream()
                        .anyMatch(one -> near.getOrDefault(one.getUUID(), 0) >= tuning.noticeTicks())
                || atMachine(noise, 0, tuning);
    }

    /**
     * Whether {@code noise} is an outpost's machine, and it is within {@code margin} blocks of bursting at its block.
     */
    private boolean atMachine(Drifters.Noise noise, double margin, DrifterTuning tuning) {
        return noise.kind() == Drifters.Kind.MACHINE
                && getBoundingBox().inflate(tuning.drilledBeside() + margin).contains(noise.pos());
    }

    /** The person whose noise draws it hears and reads it before it arrives: seconds of tell. True once someone has been told. */
    private boolean warn(ServerLevel level, Drifters.Noise noise) {
        if (!(level.getPlayerByUUID(noise.listener()) instanceof ServerPlayer person)) {
            return false;
        }
        // action-bar: creature.deepcharter.drifter_pod creature.deepcharter.drifter_foot
        // action-bar: creature.deepcharter.drifter_outpost creature.deepcharter.drifter_burst
        person.sendOverlayMessage(Component.translatable(
                switch (noise.kind()) {
                    case DRILL -> "creature.deepcharter.drifter_pod";
                    case STEPS -> "creature.deepcharter.drifter_foot";
                    case MACHINE -> "creature.deepcharter.drifter_outpost";
                    case BURST -> "creature.deepcharter.drifter_burst";
                }));
        level.playSound(
                null,
                getX(),
                getY(),
                getZ(),
                DeepSound.CREATURE_DRIFTER_HISS.event(),
                SoundSource.HOSTILE,
                HISS_VOLUME_DRAWN,
                0.8f);
        return true;
    }

    /**
     * Eases its drift toward the noise at the drift speed, or toward the way it wanders. A decoy in reach of it is the noise it heads for,
     * not the one it was drawn to ({@link DrawSources#noiseTarget}).
     */
    private void steer(ServerLevel level, boolean drawn, DrifterTuning tuning) {
        Vec3 want;
        if (drawn && memory != null) {
            Vec3 centre = position().add(0, getBbHeight() / 2, 0);
            Vec3 to = DrawSources.noiseTarget(level, centre, memory).subtract(centre);
            want = to.lengthSqr() < 1.0e-4 ? Vec3.ZERO : to.normalize().scale(tuning.driftSpeed());
            if (variant().turnsToNoise()) {
                turnTo(to);
            }
        } else {
            // Under a low roof it lies against the rock, carried by what keeps it over the ground: that is no reason to
            // turn, unless it was going that way.
            boolean intoRock = verticalCollision && (verticalCollisionBelow ? wander.y < 0 : wander.y > 0);
            if (wanderIn-- <= 0 || horizontalCollision || intoRock) {
                wanderIn = WANDER_TICKS;
                double angle = random.nextDouble() * Math.PI * 2;
                wander = new Vec3(Math.cos(angle), (random.nextDouble() - 0.5) * 0.4, Math.sin(angle))
                        .normalize()
                        .scale(tuning.wanderSpeed());
            }
            want = wander;
            if (variant().turnsToNoise()) {
                turnTo(wander.normalize());
            }
        }
        want = overTheGround(level, want);
        drift = drift.add(want.subtract(drift).scale(EASE));
        setDeltaMovement(drift);
    }

    /** Turns it a tick's worth towards {@code to}, with its whole body: only how it looks, not where it goes. */
    private void turnTo(Vec3 to) {
        // Yaw 0 looks toward +z and yaw 90 toward -x.
        float left = to.horizontalDistance() < TURN_MIN_BLOCKS
                ? 0f
                : Mth.degreesDifference(getYRot(), (float) (Mth.atan2(-to.x, to.z) * Mth.RAD_TO_DEG));
        turning += (left * TURN - turning) * TURN_EASE;
        float yaw = Mth.wrapDegrees(getYRot() + turning);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    /**
     * {@code want}, but no lower than its form hangs over the ground, so that the bell of a jellyfish comes at a
     * person's height and only the ends of its tendrils drag. Against a wall it goes where it wants: the way on may be
     * low.
     */
    private Vec3 overTheGround(ServerLevel level, Vec3 want) {
        double hang = body().hang();
        if (horizontalCollision || level.noBlockCollision(this, below(hang))) {
            return want;
        }
        boolean low = !level.noBlockCollision(this, below(hang - HANG_SLACK));
        return new Vec3(want.x, Math.max(want.y, low ? DrifterTuning.DEFAULT.driftSpeed() : 0), want.z);
    }

    /** The box from {@code blocks} under its own to its own bottom. */
    private AABB below(double blocks) {
        AABB box = getBoundingBox();
        return new AABB(box.minX, box.minY - blocks, box.minZ, box.maxX, box.minY, box.maxZ);
    }

    private void hiss(ServerLevel level, boolean drawn, DrifterTuning tuning) {
        if (hissIn-- > 0) {
            return;
        }
        float swell = swellTicks() / (float) tuning.armTicks();
        float volume = drawn ? HISS_VOLUME_DRAWN : HISS_VOLUME;
        float pitch = 0.9f + random.nextFloat() * 0.2f;
        hissIn = tuning.hissTicks() / 2 + random.nextInt(tuning.hissTicks() / 2 + 1);
        if (swell > 0) {
            boolean held = isHeld();
            volume = held ? HISS_VOLUME_HELD : HISS_VOLUME_DRAWN;
            pitch = held ? SWELL_PITCH : SWELL_PITCH + SWELL_PITCH_RISE * swell;
            hissIn = SWELL_HISS_TICKS;
        }
        level.playSound(
                null,
                getX(),
                getY(),
                getZ(),
                DeepSound.CREATURE_DRIFTER_HISS.event(),
                SoundSource.HOSTILE,
                volume,
                pitch);
        level.sendParticles(
                ParticleTypes.SPORE_BLOSSOM_AIR,
                getX(),
                getY() + getBbHeight() / 2,
                getZ(),
                HISS_FLECKS,
                getBbWidth() / 2,
                getBbHeight() / 2,
                getBbWidth() / 2,
                0.0);
    }

    /**
     * Bursts into gas where it floats, and leaves its husk: with {@code killed}, a hit did it and the zone's alarm
     * rings; a burst on touch raises nothing.
     */
    private void pop(ServerLevel level, boolean killed) {
        Vec3 middle = position().add(0, getBbHeight() / 2, 0);
        SporeClouds.release(level, middle, body().gasRadius());
        level.playSound(
                null,
                getX(),
                getY(),
                getZ(),
                DeepSound.CREATURE_DRIFTER_BURST.event(),
                SoundSource.HOSTILE,
                1.5f,
                1.0f);
        level.sendParticles(
                ParticleTypes.SPORE_BLOSSOM_AIR,
                middle.x,
                middle.y,
                middle.z,
                BURST_FLECKS,
                getBbWidth() / 2,
                getBbHeight() / 2,
                getBbWidth() / 2,
                0.05);
        if (killed) {
            DrifterAlarm.raise(level, getBlockY());
        }
        setDeltaMovement(Vec3.ZERO);
        entityData.set(BURST, 1);
    }

    /** It bursts, and the zone's alarm rings. */
    @Override
    public void die(DamageSource source) {
        boolean alreadyDead = dead;
        super.die(source);
        if (!alreadyDead && level() instanceof ServerLevel level) {
            pop(level, true);
        }
    }

    /** One that died without a hit, its health set to 0 by a command, is just gone; a husk goes by its own count. */
    @Override
    protected void tickDeath() {
        if (!level().isClientSide()) {
            discard();
        }
    }

    /** A husk is not alive to anything that asks: the zone's cap, a ping, the listener, an arrow. */
    @Override
    public boolean isAlive() {
        return super.isAlive() && !hasBurst();
    }

    /** Nothing aims at a husk, so a hand or an arrow goes through it. */
    @Override
    public boolean isPickable() {
        return super.isPickable() && !hasBurst();
    }

    /** The game's cap on monsters leaves out what a rule of its own keeps: a husk takes no other monster's place. */
    @Override
    public boolean requiresCustomPersistence() {
        return super.requiresCustomPersistence() || hasBurst();
    }

    /**
     * Only a person's hand, a projectile and an explosion pop it; what the world does to it, a fall and fire included,
     * does not. Nothing hurts a husk.
     */
    @Override
    public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
        return hasBurst()
                || !(source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                        || source.is(DamageTypeTags.IS_PROJECTILE)
                        || source.is(DamageTypeTags.IS_EXPLOSION)
                        || source.getEntity() instanceof Player);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return DeepSound.CREATURE_DRIFTER_HISS.event();
    }

    @Override
    protected @Nullable SoundEvent getDeathSound() {
        return null;
    }

    /** A bladder of gas floats. */
    @Override
    public boolean isNoGravity() {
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
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return true;
    }
}
