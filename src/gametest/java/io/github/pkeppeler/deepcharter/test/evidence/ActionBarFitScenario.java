package io.github.pkeppeler.deepcharter.test.evidence;

import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * #1769: long refusals on the action bar. Each line is sent to the player's action bar and taken as a still, and a zoom
 * of the bar's row crops the middle 320 GUI pixels: the bar is centred, so that crop is what the narrowest GUI shows.
 * Recorded on main (before) and on the branch (after).
 */
public class ActionBarFitScenario extends EvidenceScenario {
    /** The evidence window's GUI width (854 by 480 at scale 2) and the narrowest GUI's. */
    private static final int GUI_WIDTH = 427;

    private static final int NARROWEST = 320;
    /** The action bar's row: vanilla draws it 68 GUI pixels above the bottom of the 240-high GUI, backdrop included. */
    private static final int ROW_TOP = 240 - 68 - 8;

    private static final int ROW_HEIGHT = 16;

    private record Line(String still, Component text) {}

    private static final List<Line> LINES = List.of(
            new Line("mole-wrecked", Component.translatable("deepcharter.hangar.refusal.mole_wrecked")),
            new Line("no-wreck", Component.translatable("deepcharter.hangar.refusal.no_wreck")),
            new Line(
                    "missing-catalyst",
                    Component.translatable(
                            "deepcharter.hangar.refusal.missing_catalyst.prospector",
                            1,
                            Component.translatable("item.deepcharter.einsteinium"))),
            new Line(
                    "charge-hull-low",
                    Component.translatable("message.deepcharter.repair.charge_hull_low", "45.5", "19.5")),
            new Line("drifter-pod", Component.translatable("creature.deepcharter.drifter_pod")),
            new Line("charge-opens-lava", Component.translatable("message.deepcharter.repair.charge_opens_lava")));

    @Override
    protected String name() {
        return "action-bar-fit";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            for (Line line : LINES) {
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    player.sendOverlayMessage(line.text());
                });
                context.waitTicks(5); // tick-wait: the line reaches the client and its fade-in is over
                screenshot(context, line.still());
                zoomStill(
                        context,
                        line.still(),
                        line.still() + "-at-320",
                        (GUI_WIDTH - NARROWEST) / 2,
                        ROW_TOP,
                        NARROWEST,
                        ROW_HEIGHT);
                frame(context);
            }
        }
    }
}
