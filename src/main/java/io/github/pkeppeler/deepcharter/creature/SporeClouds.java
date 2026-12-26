package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The spore gas a Drifter leaves when it bursts (#973). A cloud hangs where the bladder was for {@link
 * DrifterTuning.Cloud#ticks()}, a ball as wide as its form's ({@link DrifterTuning.Body#gasRadius}). A pod with a
 * person aboard whose hull is in it loses hull for every tick, for each cloud it is in (the pilot is shielded by the
 * hull, as from lava and gas pockets); a person on foot in it is poisoned and blinded. A wreck
 * and an empty pod take nothing. Clouds are held in memory and never saved: one that a restart ends was only seconds long.
 */
public final class SporeClouds {
    /**
     * One cloud.
     *
     * @param dimension the level it hangs in
     * @param center    its middle
     * @param radius    blocks it reaches from there
     * @param born      the game time it burst
     * @param warned    when the pilot of each pod in it was last told, in game time, and each person on foot
     */
    private record Cloud(ResourceKey<Level> dimension, Vec3 center, double radius, long born, Map<UUID, Long> warned) {}

    /** The gas's colour: the cold green of the drifter's own light. */
    private static final int GREEN = 0x7CE0A0;
    /** A mote of the gas, and the puff of the burst: dust tinted green, the burst's larger. */
    private static final DustParticleOptions GAS = new DustParticleOptions(GREEN, 2.0f);

    private static final DustParticleOptions BURST = new DustParticleOptions(GREEN, 3.5f);
    /** Ticks between two puffs of the gas. A cloud sends about 35 motes a tick at most, for 8 seconds. */
    private static final int PUFF_EVERY_TICKS = 2;

    /** Motes in a puff for each square block across, so that a wide cloud is as thick to look at as a small one. */
    private static final double PUFF_PER_BLOCK = 40 / (4.5 * 4.5);

    private static final int SPORES = 8;
    /** Ticks between two lines to a pilot whose hull is in the gas: the action bar holds one for 60. */
    private static final int WARN_EVERY_TICKS = 40;

    private static final int BURST_PARTICLES = 90;

    /** Server thread only. */
    private static final List<Cloud> CLOUDS = new ArrayList<>();

    /**
     * A cloud was let out at {@code center}: the bladder burst there. Fires after the cloud is added, on the server
     * thread. The outpost feature breaks what the burst reaches (ADR 0179).
     */
    public static final Event<Released> RELEASED =
            EventFactory.createArrayBacked(Released.class, listeners -> (level, center, radius) -> {
                for (Released listener : listeners) {
                    listener.onReleased(level, center, radius);
                }
            });

    @FunctionalInterface
    public interface Released {
        void onReleased(ServerLevel level, Vec3 center, double radius);
    }

    private SporeClouds() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> CLOUDS.clear());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> CLOUDS.clear());
        ServerTickEvents.END_LEVEL_TICK.register(SporeClouds::tick);
    }

    /** Lets a cloud out at {@code center} that reaches {@code radius} blocks. */
    public static void release(ServerLevel level, Vec3 center, double radius) {
        CLOUDS.add(new Cloud(level.dimension(), center, radius, level.getGameTime(), new HashMap<>()));
        // Not at age 0 of the tick: a blow lands between two ticks of the level, which then never sees it.
        showEdge(level, center, radius);
        RELEASED.invoker().onReleased(level, center, radius);
    }

    /**
     * Shows where the gas ends for the next {@link CreatureRegistry#SPORE_GAS_TICKS}. Its dust is as dark as where it
     * hangs, and the Hollows are black, so the edge has a light of its own. With a count of 0 the reach goes as the
     * speed.
     */
    private static void showEdge(ServerLevel level, Vec3 center, double radius) {
        level.sendParticles(CreatureRegistry.SPORE_GAS, center.x, center.y, center.z, 0, radius, 0.0, 0.0, 1.0);
    }

    private static void tick(ServerLevel level) {
        DrifterTuning.Cloud tuning = DrifterTuning.DEFAULT.cloud();
        Iterator<Cloud> clouds = CLOUDS.iterator();
        while (clouds.hasNext()) {
            Cloud cloud = clouds.next();
            if (!cloud.dimension().equals(level.dimension())) {
                continue;
            }
            long age = level.getGameTime() - cloud.born();
            if (age >= tuning.ticks()) {
                clouds.remove();
                continue;
            }
            if (age > 0 && age % CreatureRegistry.SPORE_GAS_TICKS == 0) {
                showEdge(level, cloud.center(), cloud.radius());
            }
            // The gas harms from its first tick; its dust comes as the torn body goes, which it would hide.
            int torn = DrifterTuning.DEFAULT.huskTicks();
            if (age == torn) {
                level.sendParticles(
                        BURST,
                        cloud.center().x,
                        cloud.center().y,
                        cloud.center().z,
                        BURST_PARTICLES,
                        cloud.radius() / 4,
                        cloud.radius() / 4,
                        cloud.radius() / 4,
                        0.12);
            }
            if (age >= torn && age % PUFF_EVERY_TICKS == 0) {
                // Green dust filling the ball of the damage radius, so the player sees where the gas ends; the standard
                // deviation is a third of the radius, so nearly all of it is inside. The game sends it to players
                // within 32 blocks only.
                level.sendParticles(
                        GAS,
                        cloud.center().x,
                        cloud.center().y,
                        cloud.center().z,
                        (int) Math.round(PUFF_PER_BLOCK * cloud.radius() * cloud.radius()),
                        cloud.radius() / 3,
                        cloud.radius() / 3,
                        cloud.radius() / 3,
                        0.0);
            }
            if (age % 6 == 0) {
                level.sendParticles(
                        ParticleTypes.SPORE_BLOSSOM_AIR,
                        cloud.center().x,
                        cloud.center().y,
                        cloud.center().z,
                        SPORES,
                        cloud.radius() / 3,
                        cloud.radius() / 3,
                        cloud.radius() / 3,
                        0.01);
            }
            eatHulls(level, cloud);
            if (age % tuning.lookTicks() == 0) {
                choke(level, cloud, tuning);
            }
        }
    }

    /** Every pod with a person aboard whose box is in the gas loses hull. */
    private static void eatHulls(ServerLevel level, Cloud cloud) {
        double radius = cloud.radius();
        AABB reach = new AABB(cloud.center(), cloud.center()).inflate(radius);
        // entity-query: a cloud hangs where a ticking drifter burst, and it harms only a pod with a person aboard,
        // who keeps the chunk loaded; a pod the query does not see is not near anyone
        for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, reach)) {
            if (!(pod.getFirstPassenger() instanceof Player)
                    || Wrecks.isWreck(pod)
                    || pod.getBoundingBox().distanceToSqr(cloud.center()) > radius * radius) {
                continue;
            }
            HullLosses.take(pod, HullCause.SPORES, DrifterTuning.DEFAULT.hullPerTick());
            // The line stays for as long as the hull falls.
            Long last = cloud.warned().get(pod.getUUID());
            if ((last == null || level.getGameTime() - last >= WARN_EVERY_TICKS)
                    && PodSeats.onWatch(pod) instanceof ServerPlayer pilot) {
                cloud.warned().put(pod.getUUID(), level.getGameTime());
                pilot.sendOverlayMessage(Component.translatable("creature.deepcharter.spores"));
            }
        }
    }

    /** Every person on foot in the gas is poisoned and blinded: renewed at each look, so it lasts a little after they leave it. */
    private static void choke(ServerLevel level, Cloud cloud, DrifterTuning.Cloud tuning) {
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()
                    || player.isCreative()
                    || player.getVehicle() instanceof PodEntity
                    || player.getBoundingBox().distanceToSqr(cloud.center()) > cloud.radius() * cloud.radius()) {
                continue;
            }
            if (cloud.warned().putIfAbsent(player.getUUID(), level.getGameTime()) == null) {
                player.sendOverlayMessage(Component.translatable("creature.deepcharter.spores_foot"));
            }
            player.addEffect(new MobEffectInstance(MobEffects.POISON, tuning.poisonTicks(), 0));
            player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, tuning.blindTicks(), 0));
        }
    }
}
