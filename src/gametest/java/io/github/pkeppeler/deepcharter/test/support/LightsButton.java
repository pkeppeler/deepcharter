package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** The LIGHTS switch on the pod screen (#2820), found by what it can say. */
public final class LightsButton {
    private LightsButton() {}

    /** What the switch says of {@code lamps}. */
    public static String label(PodLights.Lamps lamps) {
        return Component.translatable(
                        "screen.deepcharter.pod.lights." + lamps.name().toLowerCase(Locale.ROOT))
                .getString();
    }

    public static AbstractWidget of(PodScreen screen) {
        List<String> labels =
                Arrays.stream(PodLights.Lamps.values()).map(LightsButton::label).toList();
        return ClientChecks.visibleWidgets(screen).stream()
                .filter(widget -> widget instanceof Button
                        && labels.contains(widget.getMessage().getString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the pod screen shows no lights switch"));
    }

    /** Clicks it with the real cursor. */
    public static void click(ClientGameTestContext context, PodScreen screen) {
        hover(context, screen);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    /** Puts the real cursor on it. */
    public static void hover(ClientGameTestContext context, PodScreen screen) {
        double[] at = context.computeOnClient(client -> {
            AbstractWidget button = of(screen);
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale
            };
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTick();
    }
}
