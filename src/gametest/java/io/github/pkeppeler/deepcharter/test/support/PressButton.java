package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/** The brick press's button on the pod screen (#2508), found by what it says. */
public final class PressButton {
    private PressButton() {}

    public static AbstractWidget of(PodScreen screen) {
        return ClientChecks.visibleWidgets(screen).stream()
                .filter(widget -> {
                    String label = widget.getMessage().getString();
                    return label.startsWith(Component.translatable("screen.deepcharter.pod.press", "")
                                    .getString())
                            || label.matches("\\d+/\\d+ brick");
                })
                .findFirst()
                .orElseThrow(() -> new AssertionError("the pod screen shows no press button"));
    }

    public static String label(PodScreen screen) {
        return of(screen).getMessage().getString();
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
