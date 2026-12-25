package io.github.pkeppeler.deepcharter.client.leave;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * The one door for what a client feature forgets when it leaves a server or world (#2434, ADR 0254).
 *
 * <p>Each clean-up runs on the render thread, once for each world or server left, inside {@code
 * Minecraft.disconnect}: a pause menu's leave, a kick, a stopped, crashed or silent server, and a transfer all end
 * there. It runs before the call returns, so before another connection can be made and before the title screen is
 * drawn. One that throws is logged with its feature's name, and the rest still run.
 *
 * <p>Fabric's {@code ClientPlayConnectionEvents.DISCONNECT} is not used: it fires on the network thread for a kick, and
 * {@code Minecraft.disconnect} drops the tasks queued for the render thread, so a clean-up handed to
 * {@code client.execute} can be lost.
 */
public final class ClientDisconnect {
    private record CleanUp(String feature, Runnable body) {}

    private static final List<CleanUp> CLEAN_UPS = new ArrayList<>();
    /** Whether a play connection has been made since the clean-ups last ran. Render thread only. */
    private static boolean joined;

    private ClientDisconnect() {}

    public static void init() {
        // Fired on the render thread as the play listener is built, before any play packet of it is handled.
        ClientPlayConnectionEvents.INIT.register((handler, client) -> joined = true);
    }

    /** Runs {@code body} at every leave from now on; {@code feature} names it in the log if it throws. */
    public static void onLeave(String feature, Runnable body) {
        CLEAN_UPS.add(new CleanUp(feature, body));
    }

    /** Called by {@code MinecraftDisconnectMixin} as the client leaves whatever it is in. */
    public static void leaving() {
        if (!joined) {
            return;
        }
        joined = false;
        for (CleanUp cleanUp : CLEAN_UPS) {
            try {
                cleanUp.body().run();
            } catch (RuntimeException | LinkageError | AssertionError e) {
                DeepCharter.LOGGER.error(
                        "The clean-up of {} at a disconnect failed; the others still run", cleanUp.feature(), e);
            }
        }
    }
}
