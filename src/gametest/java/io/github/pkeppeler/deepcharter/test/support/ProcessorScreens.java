package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;

/** The ore processor's screen, for a client test. */
public final class ProcessorScreens {
    private ProcessorScreens() {}

    /** Closes any screen, opens the processor at {@code processor} and waits for its line to type out. */
    public static OreProcessorScreen open(ClientGameTestContext context, BlockPos processor) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        ClientWait.until(
                context,
                "the processor screen typed out",
                client -> screen.typewriter().done(),
                client -> screen.typewriter().text());
        return screen;
    }
}
