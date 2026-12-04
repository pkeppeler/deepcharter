package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Lava as a pod hazard (SPEC section 10): a pod in or touching lava loses hull each tick, and at 0 it is a wreck (#67).
 * A radiator cuts the loss by the tier's damage multiplier. The pod shields the pilot seated in it, as it does from gas (#288):
 * lava and the burning it starts do not hurt a rider, and its fire is put out, so the hull is what lava takes. Players outside a
 * pod, and the crew of a wreck, burn by vanilla's rules. The pod flags {@link PodEntity#hullBurning()} and hisses while it burns.
 * A coolant system quenches the lava that touches it ({@link PodCoolant}, #1666).
 */
public final class LavaHazard {
    private static final int TICKS_PER_SECOND = 20;
    /** How far past the pod's box a lava block still counts as touching it. */
    public static final double TOUCH_REACH = 0.01;

    /**
     * The read mark of the one-time line that points a rider at the handbook's lava pages the first time their hull
     * burns (#1667).
     */
    public static final Identifier FIRST_BURN_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_lava_burn");

    private LavaHazard() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(LavaHazard::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(LavaHazard::allowDamage);
    }

    private static void tick(PodEntity pod) {
        // A wreck takes no hull damage, shows no burning and makes no sound.
        boolean touching = !Wrecks.isWreck(pod) && touchesLava(pod);
        // The coolant system quenches lava that has touched the hull for its prime (#1666): look again after it fires.
        if (PodCoolant.onLava(pod, touching)) {
            touching = touchesLava(pod);
        }
        pod.setHullBurning(touching);
        for (Entity rider : pod.getPassengers()) {
            if (rider.getRemainingFireTicks() > 0) {
                rider.clearFire();
            }
        }
        if (!touching) {
            return;
        }
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player) {
                explainFirstBurn(player, pod);
            }
        }
        float radiator = PodComponents.radiatorRatio(pod);
        float damage = PodHeatShield.absorb(pod, LayerTuning.DEFAULT.lavaHullPerSecond() / TICKS_PER_SECOND * radiator);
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

    /**
     * Tells a rider, once ever, why the hull burns and what holds lava off, in steps a player can take wherever they
     * are in the handbook. Unreadable marks say nothing.
     */
    private static void explainFirstBurn(ServerPlayer player, PodEntity pod) {
        if (!ReadMarks.isReadable(player) || ReadMarks.isRead(player, FIRST_BURN_MARK)) {
            return;
        }
        ReadMarks.mark(player, FIRST_BURN_MARK);
        // A pod with a coolant system burns through the prime first: the line says so, or the part looks dead (#1666).
        player.sendSystemMessage(Component.translatable(
                PodCoolant.tier(pod) > 0
                        ? "deepcharter.layer.first_lava_burn_coolant"
                        : "deepcharter.layer.first_lava_burn",
                Component.keybind("key.deepcharter.line_slab")));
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

    /** Lava in an unloaded chunk is not seen: the probe reaches over a chunk edge, and a plain read there would load the chunk. */
    public static boolean touchesLava(PodEntity pod) {
        return new LoadedBlocks(pod.level())
                .getBlockStates(pod.getBoundingBox().inflate(TOUCH_REACH))
                .anyMatch(state -> state.getFluidState().is(FluidTags.LAVA));
    }
}
