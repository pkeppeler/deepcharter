package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Lava as a pod hazard (SPEC section 10): a pod in or touching lava loses hull each tick, and at 0 it is a wreck (#67).
 * Lava burns hotter in layer 6 (#2717, {@link LayerTuning#lavaTimes}). A radiator cuts the loss by the tier's damage
 * multiplier. The pod shields the pilot seated in it, as it does from gas (#288):
 * lava and the burning it starts do not hurt a rider, and its fire is put out, so the hull is what lava takes. Players outside a
 * pod, and the crew of a wreck, burn by vanilla's rules. The pod flags {@link PodEntity#hullBurning()} and hisses while it burns.
 * A coolant system quenches the lava that touches it ({@link PodCoolant}, #1666).
 */
public final class LavaHazard {
    private static final int TICKS_PER_SECOND = 20;
    /** How far past the pod's box a lava block still counts as touching it. */
    public static final double TOUCH_REACH = 0.01;

    /** The read mark of the one-time warning on the first burn (#1667). */
    public static final Identifier FIRST_BURN_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_lava_burn");

    /* A rider who has had the warning and not yet the line about brick. */
    private static final Identifier BRICK_OWED_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/lava_brick_owed");

    /* A rider who has had the warning in a pod with coolant and not yet the line about its canisters. */
    private static final Identifier COOLANT_OWED_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/lava_coolant_owed");

    private LavaHazard() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(LavaHazard::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(LavaHazard::allowDamage);
    }

    private static void tick(PodEntity pod) {
        // A wreck takes no hull damage, shows no burning and makes no sound.
        boolean touching = !Wrecks.isWreck(pod) && isInLava(pod);
        // The coolant system quenches lava that has touched the hull for its prime (#1666): look again after it fires.
        if (PodCoolant.onLava(pod, touching)) {
            touching = isInLava(pod);
        }
        pod.setHullBurning(touching);
        for (Entity rider : pod.getPassengers()) {
            if (rider.getRemainingFireTicks() > 0) {
                rider.clearFire();
            }
        }
        if (!touching) {
            if (!Wrecks.isWreck(pod)) {
                for (Entity rider : pod.getPassengers()) {
                    if (rider instanceof ServerPlayer player) {
                        explainAfter(player, pod);
                    }
                }
            }
            return;
        }
        // A brick's spit (#715) has lines of its own: a pod need not flee it.
        if (touchesLava(pod)) {
            for (Entity rider : pod.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    explainFirstBurn(player, pod);
                }
            }
        }
        float radiator = PodComponents.radiatorRatio(pod);
        float times = times(pod);
        float damage = PodHeatShield.absorb(
                pod, LayerTuning.DEFAULT.lavaHullPerSecond() * times / TICKS_PER_SECOND * radiator, times);
        HullLosses.take(pod, HullCause.LAVA, damage);
        if (damage > 0f && pod.tickCount % LayerTuning.DEFAULT.lavaCueTicks() == 0) {
            pod.level()
                    .playSound(
                            null,
                            pod.getX(),
                            pod.getY(),
                            pod.getZ(),
                            DeepSound.POD_HULL_BURNING.event(),
                            SoundSource.NEUTRAL);
        }
    }

    /** How many times as fast as at the top lava burns {@code pod} where it is. */
    public static float times(PodEntity pod) {
        // Unbuilt depth is under the last layer, and burns as it does.
        int layer = LayerChain.layerAt(pod.level(), pod.getBlockY())
                .map(LayerChain.Band::layer)
                .orElseGet(() -> pod.getBlockY() < CampaignBands.SURFACE.minY() && LayerChain.isCampaign(pod.level())
                        ? CampaignBands.lastLayer()
                        : LayerChain.SURFACE);
        return LayerTuning.DEFAULT.lavaTimes(layer, pod.maxHull());
    }

    /**
     * Tells a rider, once ever, what to do while their hull burns: one short line, for there are seconds to act. What
     * holds lava off for good is said once the pod is out of it ({@link #explainAfter}). Unreadable marks say nothing.
     */
    private static void explainFirstBurn(ServerPlayer player, PodEntity pod) {
        if (!ReadMarks.isReadable(player) || ReadMarks.isRead(player, FIRST_BURN_MARK)) {
            return;
        }
        ReadMarks.mark(player, FIRST_BURN_MARK);
        if (PodCoolant.tier(pod) > 0) {
            ReadMarks.mark(player, COOLANT_OWED_MARK);
        }
        // A pilot with brick to lay where they are stays and lines: up is the way that lava and water close (#2792).
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot && PodLining.canCover(pod, pilot)) {
            player.sendSystemMessage(
                    player == pilot
                            ? Component.translatable(
                                    "deepcharter.layer.first_lava_burn_brick",
                                    Component.keybind("key.deepcharter.line_slab"))
                            : Component.translatable("deepcharter.layer.first_lava_burn_crew"));
            return;
        }
        // Who has brick aboard knows where it comes from.
        ReadMarks.mark(player, BRICK_OWED_MARK);
        // A pod with coolant in its rack burns through the prime first: the line says so, or the part looks dead
        // (#1666). A dry rack primes nothing (#2770).
        player.sendSystemMessage(Component.translatable(
                PodCoolant.quenches(pod) > 0
                        ? "deepcharter.layer.first_lava_burn_coolant"
                        : "deepcharter.layer.first_lava_burn"));
    }

    /** What is said once the pod is out of the lava: what its coolant needs, and where brick comes from. */
    private static void explainAfter(ServerPlayer player, PodEntity pod) {
        if (!ReadMarks.isReadable(player)) {
            return;
        }
        if (ReadMarks.isRead(player, COOLANT_OWED_MARK)) {
            ReadMarks.unmark(player, COOLANT_OWED_MARK);
            if (PodCoolant.tier(pod) > 0) {
                player.sendSystemMessage(Component.translatable("deepcharter.layer.lava_brick.coolant"));
            }
        }
        if (ReadMarks.isRead(player, BRICK_OWED_MARK)) {
            ReadMarks.unmark(player, BRICK_OWED_MARK);
            explainBrick(player);
        }
    }

    /** The line about brick, by how far the crew is with the Brickworks (#2206). */
    private static void explainBrick(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        // A town built before the Brickworks has no such building to send anyone to.
        String state = Buildings.isAwake(server, Building.BRICKWORKS) || !Buildings.stands(server, Building.BRICKWORKS)
                ? "awake"
                : FuseFinds.isDue(server, Building.BRICKWORKS) ? "no_fuse" : "fuse_found";
        player.sendSystemMessage(Component.translatable(
                "deepcharter.layer.lava_brick." + state, Component.keybind("key.deepcharter.line_slab")));
    }

    /** A pilot seated in a working pod takes no damage from lava and none from {@code on_fire}, whatever lit it; everything else is vanilla's. */
    private static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        boolean shieldedDamage = source.is(DamageTypes.LAVA) || source.is(DamageTypes.ON_FIRE);
        if (shieldedDamage && entity.getVehicle() instanceof PodEntity pod && !Wrecks.isWreck(pod)) {
            // Lava lights its victim before it hurts, and the rider ticks after the pod: put the fire out here, or the
            // pilot burns between pod ticks.
            entity.clearFire();
            return false;
        }
        return true;
    }

    /** Lava touches the pod, or a cracked brick of its lining spits some at it (#715). */
    private static boolean isInLava(PodEntity pod) {
        return touchesLava(pod) || LiningStrain.spits(pod);
    }

    /** Lava in an unloaded chunk is not seen: the probe reaches over a chunk edge, and a plain read there would load the chunk. */
    public static boolean touchesLava(PodEntity pod) {
        return new LoadedBlocks(pod.level())
                .getBlockStates(pod.getBoundingBox().inflate(TOUCH_REACH))
                .anyMatch(state -> state.getFluidState().is(FluidTags.LAVA));
    }
}
