package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

/**
 * The heat shield (#482, #712), rung 3 of the lava ladder: while lava touches a shielded pod, each tick's lava damage is soaked by burning a slag brick,
 * {@link PodHeatShieldTuning.Tier#hullPerBrick} of hull at a time, in place of the hull. The bricks are the liner's, rack first, then the seated pilot's pack if
 * {@link PodLining#mayUseStores} allows; the top tier ({@link PodHeatShieldTuning.Tier#packFirst}) takes the pack first and leaves the rack for lining. The rack
 * burns for any pilot or none; only the pack is gated (decision A, #482). With no brick left the lava takes the hull
 * at the full rate. It soaks lava, and from tier 3 a share of a gas blast too.
 */
public final class PodHeatShield {
    /**
     * What is left of the brick now burning, 0 to 1, for each shielded pod, server side. A pod with no entry is on a
     * fresh brick.
     */
    private static final Map<PodEntity, Float> SOAK = new WeakHashMap<>();

    private PodHeatShield() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodHeatShield::afterTick);
    }

    /** The tier of the pod's heat shield: 0 for none, a void part or an unreadable one. */
    public static int tier(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.HEAT_SHIELD);
    }

    /**
     * The lava hull damage of one tick that gets past the shield, from the {@code damage} the lava deals, burning
     * {@code times} as hot as at the top. Burns the bricks that soak the rest: a brick soaks as many times the hull
     * there, so it buys the same seconds at any depth (#2717). Server only.
     */
    public static float absorb(PodEntity pod, float damage, float times) {
        int tier = tier(pod);
        return tier == 0 ? damage : soak(pod, PodHeatShieldTuning.DEFAULT.tier(tier), damage, times);
    }

    /** Whether {@link #absorb} would let none of {@code damage} past, on the bricks the shield can burn now. */
    static boolean soaksAll(PodEntity pod, float damage, float times) {
        int tier = tier(pod);
        return tier > 0
                && SOAK.getOrDefault(pod, 0f)
                                + pod.glazeBricks()
                                        * PodHeatShieldTuning.DEFAULT.tier(tier).hullPerBrick()
                                        * times
                        >= damage;
    }

    /**
     * The hull that a gas blast costs past the shield, which soaks a share of it from tier 3. A wreck's shield soaks
     * none, as with lava. Server only.
     */
    public static float absorbGas(PodEntity pod, float blast) {
        int tier = tier(pod);
        if (tier == 0 || Wrecks.isWreck(pod)) {
            return blast;
        }
        PodHeatShieldTuning.Tier shield = PodHeatShieldTuning.DEFAULT.tier(tier);
        float soaked = blast * shield.gasShare();
        return soaked == 0f ? blast : blast - soaked + soak(pod, shield, soaked, 1f);
    }

    private static float soak(PodEntity pod, PodHeatShieldTuning.Tier shield, float damage, float times) {
        // A share of a brick and not hull, so what layer 6's lava leaves of one soaks no more gas than any other.
        float brick = shield.hullPerBrick() * times;
        float soak = SOAK.getOrDefault(pod, 0f) * brick;
        boolean burned = false;
        while (soak < damage && burnBrick(pod, shield.packFirst())) {
            soak += brick;
            burned = true;
        }
        if (burned) {
            // Once, however many bricks: a gas blast burns several in one tick.
            pod.level()
                    .playSound(
                            null,
                            pod.getX(),
                            pod.getY(),
                            pod.getZ(),
                            DeepSound.POD_GLAZE_BURN.event(),
                            SoundSource.NEUTRAL);
        }
        float absorbed = Math.min(soak, damage);
        SOAK.put(pod, (soak - absorbed) / brick);
        return damage - absorbed;
    }

    /** Burns one brick; false when there is none to burn. The pack is tried first when {@code packFirst}, else last. */
    private static boolean burnBrick(PodEntity pod, boolean packFirst) {
        return packFirst ? burnFromPack(pod) || burnFromRack(pod) : burnFromRack(pod) || burnFromPack(pod);
    }

    private static boolean burnFromRack(PodEntity pod) {
        if (PodLining.readable(pod).filter(state -> state.bricks() > 0).isEmpty()) {
            return false;
        }
        PodLining.modify(pod, state -> state.takingBricks(1));
        return true;
    }

    private static boolean burnFromPack(PodEntity pod) {
        Optional<ServerPlayer> pack = pilotWithPack(pod);
        if (pack.isEmpty()) {
            return false;
        }
        PodLining.takeCarried(pack.get().getInventory());
        return true;
    }

    /** The pilot, if the pod has a seated one who may use its stores and carries a brick. */
    private static Optional<ServerPlayer> pilotWithPack(PodEntity pod) {
        return Optional.ofNullable(PodSeats.onWatch(pod))
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .filter(pilot -> PodLining.mayUseStores(pod, pilot) && PodLining.carried(pilot.getInventory()) > 0);
    }

    /** Keeps the count the HUD reads: the bricks the shield can burn now, 0 for a pod with none. */
    private static void afterTick(PodEntity pod) {
        if (tier(pod) == 0) {
            SOAK.remove(pod);
            pod.setGlazeBricks(0);
            return;
        }
        int pack = PodSeats.onWatch(pod) instanceof ServerPlayer pilot && PodLining.mayUseStores(pod, pilot)
                ? PodLining.carried(pilot.getInventory())
                : 0;
        pod.setGlazeBricks(PodLining.of(pod).bricks() + pack);
    }
}
