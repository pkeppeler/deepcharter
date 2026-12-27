package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "town-lighting" for #2198: from outside the west gate, the dark town and then the light running
 * through it from the breaker; stills of both from the same place, of the whole town from over the gate, and of the
 * breaker and the fuse box before and after.
 */
public class TownLightingScenario extends EvidenceScenario {
    /** Ticks between two frames: the GIF plays the lighting at about its own speed. */
    private static final int TICKS_PER_FRAME = 2;

    private static final int SETTLE_TICKS = 100;
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "town-lighting";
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
            BlockPos centre = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> Colony.placed(server).orElseThrow().center());
            BlockPos breaker = singleplayer
                    .getServer()
                    .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
            ClientChecks.withRenderDistance(
                    context,
                    8,
                    () -> ClientChecks.withHudHidden(context, () -> {
                        singleplayer
                                .getServer()
                                .runOnServer(server -> server.getPlayerList()
                                        .getPlayers()
                                        .getFirst()
                                        .setGameMode(GameType.SPECTATOR));

                        // East of the gate post, which would otherwise stand in front of the fuse box (#2217).
                        Vec3 atBreaker = Vec3.atCenterOf(breaker).add(-1.3, 0.8, -2.2);
                        Vec3 breakerAim = Vec3.atCenterOf(breaker).add(0, 0, 0.5);
                        Vec3 outside = Vec3.atCenterOf(centre).add(-53, 6, -5);
                        Vec3 outsideAim = Vec3.atCenterOf(centre).add(-20, 6, -7);
                        Vec3 above = Vec3.atCenterOf(centre).add(-62, 30, 20);
                        Vec3 aboveAim = Vec3.atCenterOf(centre).add(-8, 2, -10);

                        look(context, singleplayer, atBreaker, breakerAim);
                        screenshot(context, "breaker-and-fuse-box-dark");
                        look(context, singleplayer, above, aboveAim);
                        screenshot(context, "town-from-above-dark");
                        look(context, singleplayer, outside, outsideAim);
                        screenshot(context, "town-from-outside-the-gate-dark");
                        tickFrames(context, 10);

                        int ticks = singleplayer.getServer().computeOnServer(server -> {
                            Terminals.powerOn(
                                    server.getPlayerList().getPlayers().getFirst());
                            return TownLights.lightingTicks(server);
                        });
                        for (int tick = 0; tick < ticks + 30; tick += TICKS_PER_FRAME) {
                            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's frame rate
                            frame(context);
                        }
                        context.waitTicks(SETTLE_TICKS); // tick-wait: the light engine settles before the stills
                        readmeStill(context, "town-from-outside-the-gate-lit");
                        look(context, singleplayer, above, aboveAim);
                        readmeStill(context, "town-from-above-lit");
                        look(context, singleplayer, atBreaker, breakerAim);
                        screenshot(context, "breaker-and-fuse-box-lit");
                    }));
        }
    }

    /** A README still: cleared of particles first, as a dust mote by the camera draws as a large flat square. */
    private void readmeStill(ClientGameTestContext context, String name) {
        context.runOnClient(client -> client.particleEngine.clearParticles());
        screenshot(context, name);
    }

    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks are sent, lit and meshed before a still
    }
}
