package io.github.pkeppeler.deepcharter.client.pod;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarBurstPayload;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.pod.SonarEcho;
import io.github.pkeppeler.deepcharter.pod.SonarMarkPayload;
import io.github.pkeppeler.deepcharter.pod.SonarPingPayload;
import java.util.Optional;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * The navigator's keys: V pings the sonar and, held, bursts it ({@link #hold}), and G marks the echo they are looking
 * toward ({@link SonarAim}), or takes its mark off. The server decides what each does, and tells the player when it
 * refuses.
 */
public final class SonarKeys {
    public static final KeyMapping PING = new KeyMapping(
            "key.deepcharter.sonar_ping",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_V,
            HandbookKeys.OPEN.getCategory());

    public static final KeyMapping MARK = new KeyMapping(
            "key.deepcharter.sonar_mark",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_G,
            HandbookKeys.OPEN.getCategory());

    private SonarKeys() {}

    public static void register() {
        KeyMappingHelper.registerKeyMapping(PING);
        KeyMappingHelper.registerKeyMapping(MARK);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean clicked = false;
            while (PING.consumeClick()) {
                clicked = true;
            }
            // A key held down clicks again and again, and one held through a screen is down as it closes: neither is a
            // press. Without the burst each click still pings.
            if (clicked && !(wasDown && burstFitted(client))) {
                press(client, () -> ping(client));
            }
            hold(client);
            wasDown = client.gui.screen() != null || PING.isDown();
            while (MARK.consumeClick()) {
                press(client, () -> mark(client));
            }
        });
    }

    /** Whether the ping key was down at the last tick, or a screen was open, behind which no key says so. */
    private static boolean wasDown;
    /** Whether the key is down by a press of its own, which is what a burst takes. */
    private static boolean pressed;
    /** Ticks the ping key has been held, up to the burst it makes; 0 when it is up or has nothing to burst. */
    private static int held;
    /** Whether a press waits for the key to come up, to be a ping if it was not the start of a burst. */
    private static boolean waits;

    /**
     * Pings at once, but for a press while the sonar still rings from the last ping: the server would refuse it, and
     * whoever goes on to hold the key for a burst would first read that they may not.
     */
    private static void ping(Minecraft client) {
        pressed = true;
        waits = SonarHud.frame(client)
                .filter(frame ->
                        PodSonarBurst.fitted(frame.pod()) && frame.state().charged(frame.now()) < 1f)
                .isPresent();
        if (!waits) {
            ClientPlayNetworking.send(new SonarPingPayload());
        }
    }

    /**
     * The ping goes out as the key goes down, and, held for {@link SonarBurstTuning#holdTicks} more, it swells into a
     * burst (#928), once for each press.
     */
    private static void hold(Minecraft client) {
        LocalPlayer player = client.player;
        if (!pressed
                || !PING.isDown()
                || player == null
                || client.gui.screen() != null
                || !(player.getVehicle() instanceof PodEntity pod)
                || !PodSeat.isNavigator(pod, player)
                || !PodSonarBurst.fitted(pod)) {
            held = 0;
            pressed = false;
            if (waits) {
                waits = false;
                press(client, () -> ClientPlayNetworking.send(new SonarPingPayload()));
            }
            return;
        }
        int needed = SonarBurstTuning.DEFAULT.holdTicks();
        if (held < needed && ++held == needed) {
            waits = false;
            ClientPlayNetworking.send(new SonarBurstPayload());
        }
    }

    private static boolean burstFitted(Minecraft client) {
        return client.player != null
                && client.player.getVehicle() instanceof PodEntity pod
                && PodSonarBurst.fitted(pod);
    }

    /** How far the key is held toward a burst, under 1; 0 again once that has gone out. */
    static float swelling() {
        int needed = SonarBurstTuning.DEFAULT.holdTicks();
        return held == needed ? 0f : (float) held / needed;
    }

    /**
     * Runs {@code navigatorAction} for the navigator. A pilot who presses a sonar key in the pod is told on the action bar that it is the
     * navigator's (the server says the same to anyone who gets a packet through); a player on foot or in a screen gets nothing.
     */
    private static void press(Minecraft client, Runnable navigatorAction) {
        LocalPlayer player = client.player;
        if (player == null || client.gui.screen() != null || !(player.getVehicle() instanceof PodEntity pod)) {
            return;
        }
        if (PodSeat.isNavigator(pod, player)) {
            navigatorAction.run();
        } else {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.sonar.not_navigator"));
        }
    }

    private static void mark(Minecraft client) {
        Optional<SonarEcho> aimed = SonarHud.frame(client).flatMap(SonarHud.Frame::aimed);
        if (aimed.isPresent()) {
            ClientPlayNetworking.send(new SonarMarkPayload(aimed.get().pos()));
        } else if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable("deepcharter.pod.sonar.no_aim"));
        }
    }
}
