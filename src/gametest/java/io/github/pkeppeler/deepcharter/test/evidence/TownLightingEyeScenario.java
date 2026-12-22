package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "town-lighting-eye" for #2198: what the player sees, HUD on. Where a new player stands, a dead
 * terminal with its line, the breaker at the press, and the town lighting from there.
 */
public class TownLightingEyeScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 2;
    private static final int SETTLE_TICKS = 100;
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "town-lighting-eye";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ClientWait.until(
                    context,
                    "the colony",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(server -> Colony.placed(server).isPresent()),
                    () -> "no colony");
            ClientChecks.withRenderDistance(context, 8, () -> {
                singleplayer.getServer().runOnServer(server -> {
                    var player = server.getPlayerList().getPlayers().getFirst();
                    player.setGameMode(GameType.SURVIVAL);
                    Charters.found(server, player.getUUID(), "Gate Crew");
                });
                context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks round the spawn are sent, lit and meshed
                putAway(context);
                context.waitTicks(1); // tick-wait: the next frame is drawn without them
                screenshot(context, "spawn-view-dark");

                BlockPos pump = singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow());
                Direction front = singleplayer
                        .getServer()
                        .computeOnServer(server -> server.overworld()
                                .getBlockState(pump)
                                .getValue(BlockStateProperties.HORIZONTAL_FACING));
                Vec3 atPump = Vec3.atBottomCenterOf(pump.relative(front, 2));
                look(context, singleplayer, atPump, Vec3.atCenterOf(pump).add(0, 0.4, 0));
                putAway(context);
                context.getInput().pressKey(options -> options.keyUse);
                context.waitTicks(5); // tick-wait: the refusal line reaches the action bar
                screenshot(context, "dead-terminal-and-its-line");

                BlockPos breaker = singleplayer
                        .getServer()
                        .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
                singleplayer
                        .getServer()
                        .runOnServer(server -> server.getPlayerList()
                                .getPlayers()
                                .getFirst()
                                .getInventory()
                                .setItem(0, new ItemStack(TownFuse.ITEM)));
                // The one cell in front of it: the next one west is the gate post.
                Vec3 atBreaker = Vec3.atBottomCenterOf(breaker.west());
                Vec3 breakerAim = Vec3.atCenterOf(breaker);
                look(context, singleplayer, atBreaker, breakerAim);
                putAway(context);
                context.waitTicks(1); // tick-wait: the next frame is drawn without them
                screenshot(context, "breaker-at-the-press");
                tickFrames(context, 10);
                context.getInput().pressKey(options -> options.keyUse);
                context.waitTicks(4); // tick-wait: the lever goes up under the crosshair
                ClientChecks.require(
                        singleplayer
                                .getServer()
                                .computeOnServer(server -> TownPower.get(server).powered()),
                        "the press should put the fuse in");
                frame(context);
                // Look up the street, as a player does when the lamps start.
                teleportLooking(singleplayer, atBreaker, atBreaker.add(0, EYE, 0), atBreaker.add(30, 4, -4));
                for (int tick = 0; tick < 130; tick += TICKS_PER_FRAME) {
                    context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's frame rate
                    frame(context);
                }
                putAway(context);
                context.waitTicks(1); // tick-wait: the next frame is drawn without them
                screenshot(context, "up-the-street-lit");
            });
        }
    }

    /** Every transmission and chat line, put away so none covers the view. */
    private static void putAway(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, Vec3 target) {
        teleportLooking(singleplayer, feet, feet.add(0, EYE, 0), target);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks are sent, lit and meshed before a still
    }
}
