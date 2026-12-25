package io.github.pkeppeler.deepcharter.client.fuel;

import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The tier 2 return gauge's point-of-no-return chime (#1275): once, in the cab, when the tank falls to near the fuel
 * the climb home takes ({@link ReturnGauge#chimes}), for the pilot, who sees the pod's gauges and hears the low-fuel
 * beep ({@link PodSeat#showsPodStatus}). It sounds again only after the tank has been well clear of the mark. As it
 * sounds the mark flashes in the warning colour for {@link #FLASH_TICKS} ({@link #flashLit}), so a pilot with the
 * sound down still sees it, and a log line records it. Once per seat: a pilot who boards a pod already near its mark
 * hears it at once.
 */
public final class ReturnChime {
    private static final Logger LOGGER = LoggerFactory.getLogger(ReturnChime.class);

    /** Client ticks the mark flashes for after the chime: two seconds. */
    public static final int FLASH_TICKS = 40;

    /** Client ticks of each half of a flash: lit, then unlit. */
    private static final int FLASH_HALF_TICKS = 5;

    /** Over the engine's loops and under every alarm: it informs, and the tank still holds the way home. */
    private static final float VOLUME = 0.5f;

    /** Client ticks since the chime last sounded, or past {@link #FLASH_TICKS} when it has not lately. */
    private static int sinceChime = FLASH_TICKS;

    /** The pod the chime last watched: a new seat starts armed. */
    private static @Nullable UUID watched;

    private static boolean armed = true;

    private ReturnChime() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ReturnChime::tick);
    }

    /** Whether the mark is drawn in the warning colour this tick: the lit half of a flash after the chime. */
    public static boolean flashLit() {
        return sinceChime < FLASH_TICKS && (sinceChime / FLASH_HALF_TICKS) % 2 == 0;
    }

    private static void tick(Minecraft client) {
        if (sinceChime < FLASH_TICKS) {
            sinceChime++;
        }
        if (client.player == null
                || !(client.player.getVehicle() instanceof PodEntity pod)
                || !PodSeat.showsPodStatus(pod, client.player)
                || pod.stranded()) {
            watched = null;
            armed = true;
            sinceChime = FLASH_TICKS;
            return;
        }
        if (!pod.getUUID().equals(watched)) {
            watched = pod.getUUID();
            armed = true;
        }
        Optional<ReturnGauge.Mark> mark = ReturnGauge.mark(pod);
        if (mark.isEmpty()) {
            return;
        }
        if (ReturnGauge.chimes(armed, pod.fuel(), mark.get())) {
            armed = false;
            sinceChime = 0;
            LOGGER.info(
                    "Return chime: the tank at {}% nears the mark at {}%",
                    String.format(Locale.ROOT, "%.1f", pod.fuel()),
                    String.format(Locale.ROOT, "%.1f", mark.get().percent()));
            client.getSoundManager().play(SimpleSoundInstance.forUI(DeepSound.FUEL_RETURN_CHIME.event(), 1.0f, VOLUME));
        } else if (!armed && ReturnGauge.rearms(pod.fuel(), mark.get())) {
            armed = true;
        }
    }
}
