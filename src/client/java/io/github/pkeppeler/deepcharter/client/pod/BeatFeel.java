package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.pod.BeatJar;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

/**
 * What a rider feels when the beat of layer 7 jars their pod (#2813, ADR 0339): the cab jolts once by the share of the
 * hull that went, the HULL gauge turns red for a while, and a jar worth an alarm tilts the view and sounds it. The
 * client knows a jar by the hull that went during a stroke, so nothing is sent for it. The view's tilt and the jolt
 * follow vanilla's Damage Tilt.
 */
public final class BeatFeel {
    /** Ticks after a stroke in which the hull that a jar took may still arrive. */
    private static final int LATE = 10;

    /** The least share of the hull that sounds the alarm and tilts the view. */
    private static final float HARD = 0.2f;

    private static final float VOLUME = 0.54f;

    private static @Nullable PodEntity pod;
    private static float hull;
    private static float share;
    /** Ticks since the last jar; past every effect of it when there was none. */
    private static int since = Integer.MAX_VALUE;

    private BeatFeel() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(BeatFeel::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || !(player.getVehicle() instanceof PodEntity seat)) {
            pod = null;
            since = Integer.MAX_VALUE;
            return;
        }
        if (seat != pod) {
            pod = seat;
            hull = seat.hull();
            since = Integer.MAX_VALUE;
            return;
        }
        float lost = hull - seat.hull();
        hull = seat.hull();
        if (since < Integer.MAX_VALUE) {
            since++;
        }
        boolean onTheBeat = Beat.at(seat.level(), seat.getBlockY())
                .filter(beat -> beat.since() < BeatTuning.DEFAULT.stroke() + LATE)
                .isPresent();
        if (onTheBeat && lost > 0f && lost >= BeatJar.cost(seat) - 1f) {
            jarred(client, player, lost / seat.maxHull());
        }
    }

    private static void jarred(Minecraft client, LocalPlayer player, float lost) {
        share = lost;
        since = 0;
        if (lost >= HARD) {
            player.animateHurt(player.getYRot());
            client.getSoundManager()
                    .play(SimpleSoundInstance.forUI(DeepSound.ALARM_HULL_CRITICAL.event(), 1.0f, VOLUME));
        }
    }

    /**
     * How far the cab of {@code seat} is off its place, in blocks: a swing that dies away, wider for a harder jar and 0
     * for any pod but the player's own.
     */
    static float jolt(PodEntity seat, float partialTick) {
        CockpitLook.BeatLook look = CockpitLook.current().beat();
        if (seat != pod || since >= look.joltTicks()) {
            return 0f;
        }
        float left = 1 - (since + partialTick) / look.joltTicks();
        if (left <= 0) {
            return 0f;
        }
        // By the square root, so that a small jar is a tick and not nothing beside one of half a hull.
        float reach = (float) (look.joltBlocks() * Math.sqrt(Math.min(1, share * 2)));
        float tilt = Minecraft.getInstance().options.damageTiltStrength().get().floatValue();
        return reach * tilt * left * left * Mth.cos((since + partialTick) * JOLT_RATE);
    }

    /** Radians a tick: a swing over and back in about a third of a second. */
    private static final float JOLT_RATE = 0.9f;

    /** Whether the HULL gauge of {@code seat} still shows the last jar. */
    static boolean flashes(PodEntity seat) {
        CockpitLook.BeatLook look = CockpitLook.current().beat();
        return seat == pod && share >= look.flashShare() && since < look.flashTicks();
    }
}
