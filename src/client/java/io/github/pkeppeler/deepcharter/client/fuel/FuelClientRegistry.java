package io.github.pkeppeler.deepcharter.client.fuel;

import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;

/** Registers the fuel pump's screen and the line on a fuel can's tooltip that says what is in it. */
public final class FuelClientRegistry {
    private static final int AFTER_NAME = 1;

    private FuelClientRegistry() {}

    public static void register() {
        TerminalScreens.register(TerminalTypes.FUEL_PUMP, FuelPumpScreen::new);
        // lang-fit: tooltip
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) ->
                lines.addAll(Math.min(AFTER_NAME, lines.size()), FuelCan.tooltip(stack)));
    }
}
