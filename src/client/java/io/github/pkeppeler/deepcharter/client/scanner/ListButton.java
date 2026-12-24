package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import java.util.Optional;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The button on a map that opens the waypoint list (#2289), which closes to the map again. */
final class ListButton {
    static final int WIDTH = 62;
    static final int HEIGHT = 11;

    private ListButton() {}

    /** The button of {@code map}, its top right corner at ({@code right}, {@code top}) and its label in the map's {@code type}. */
    static CrtButton at(Screen map, int right, int top, UnaryOperator<Component> type) {
        return new CrtButton(
                right - WIDTH,
                top,
                WIDTH,
                HEIGHT,
                type.apply(Component.translatable("screen.deepcharter.waypoints.open")),
                button -> ClientWaypoints.openList(Minecraft.getInstance(), Optional.of(map)));
    }
}
