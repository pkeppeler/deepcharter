package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** The money line as the game draws it now, for a client test. Client thread. */
public final class MoneyLine {
    private MoneyLine() {}

    /** Its rows on the window's GUI, joined by two spaces; empty when it is not drawn. */
    public static String read(Minecraft client) {
        return AccountHud.placed(
                        client,
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight())
                .map(line -> line.rows().stream().map(Component::getString).collect(Collectors.joining("  ")))
                .orElse("");
    }
}
