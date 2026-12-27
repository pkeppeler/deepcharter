package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hush-ripples" for #920: the resting skin from the shrine's floor, by the game's own light, as a
 * crewmate beside the camera walks, sprints, breaks blocks by hand and pings from a pod, each named on the screen.
 */
public class HushRipplesScenario extends EvidenceScenario {
    private static final int LIGHT_RADIUS = 16;
    private static final int TICKS_PER_FRAME = 2;
    /** Ticks each noise goes on for: three ripples of one that goes on. */
    private static final int NOISE_TICKS = 60;
    /** Ticks in which the last ripple of one has crossed the skin before the next begins. */
    private static final int BETWEEN_TICKS = 50;
    /** Ticks after a ripple starts at which its crest stands well out from its middle. */
    private static final int STILL_AFTER = 12;

    /** As that for a noise that is over at once: its frames take ticks of their own. */
    private static final int SOON_AFTER = 6;

    /** Ticks between two ripples of a noise that goes on ({@code HushEar}). */
    private static final int RIPPLE_EVERY = 20;

    /** Ticks between two blocks broken, a little over what the skin takes between two. */
    private static final int BREAK_EVERY = 25;

    private Vec3 stage = Vec3.ZERO;

    @Override
    protected String name() {
        return "hush-ripples";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        MockPlayer[] mate = {null};
        PodEntity[] pod = {null};
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            ClientChecks.withRenderDistance(context, HushShrineStage.RENDER_CHUNKS, () -> {
                Vec3 middle = game.getServer().computeOnServer(HushScenario::shrine);
                stage = middle.add(-4, 0, 9);
                Vec3 camera = stage.add(0, 0, 4.5);
                HushScenario.look(game, camera, stage.add(0, 28, -4));
                ClientWait.arrived(context, game.getServer());
                ClientWait.lightSettled(
                        context, game.getServer(), BadgerShrine.LAYER, (int) stage.x, (int) stage.z, LIGHT_RADIUS);
                context.waitTicks(60); // tick-wait: the shrine's chunks tick
                game.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    mate[0] = MockPlayers.join(server, "Dace", player.level(), stage);
                    mate[0].player().setGameMode(GameType.SURVIVAL);
                    pod[0] = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
                    pod[0].setPos(stage.add(6, 0, 0));
                    pod[0].setFuel(100f);
                    player.level().addFreshEntity(pod[0]);
                });
                context.runOnClient(client -> {
                    client.gui.hud.getChat().clearMessages(false);
                    client.gui.toastManager().clear();
                    ObjectiveHud.toggle();
                });
                HushScenario.look(game, camera, stage.add(0, 28, -4));
                context.waitTicks(5); // tick-wait: the server's line that the objective is hidden reaches the client
                context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
                ServerPlayer dace =
                        Objects.requireNonNull(mate[0], "the crewmate joined").player();
                film(context, game, "", tick -> {}, 20);
                noise(
                        context,
                        game,
                        "A walk",
                        "hush-ripples-1-a-walk",
                        RIPPLE_EVERY + STILL_AFTER,
                        tick -> pace(dace, tick, 0.21));
                noise(context, game, "A sprint", "hush-ripples-2-a-sprint", RIPPLE_EVERY + STILL_AFTER, tick -> {
                    dace.setSprinting(true);
                    pace(dace, tick, 0.28);
                });
                noise(context, game, "A block broken by hand", "hush-ripples-3-a-block-broken", SOON_AFTER, tick -> {
                    if (tick % BREAK_EVERY == 0) {
                        // SHORTCUT: the block is set down for the hand to break, and breaks at once.
                        BlockPos block = BlockPos.containing(stage).offset(2, 0, 0);
                        dace.level().setBlockAndUpdate(block, Blocks.DIRT.defaultBlockState());
                        dace.gameMode.destroyBlock(block);
                    }
                });
                noise(context, game, "A sonar ping", "hush-ripples-4-a-sonar-ping", SOON_AFTER, tick -> {
                    if (tick == 0 && PodSonar.ping(pod[0]) != PodSonar.Result.PINGED) {
                        throw new AssertionError("the pod should ping");
                    }
                });
                game.getServer().runOnServer(server -> mate[0].leave());
            });
        }
    }

    /** {@code dace} goes round a small ring at {@code pace} blocks a tick. */
    private void pace(ServerPlayer dace, int tick, double pace) {
        double angle = tick * pace / 1.5;
        dace.setPos(stage.x + 1.5 * Math.cos(angle), stage.y, stage.z + 1.5 * Math.sin(angle));
    }

    /** Has {@code act} run for its ticks from a ripple's beat on, and takes a still {@code stillAt} ticks in. */
    private void noise(
            ClientGameTestContext context,
            TestSingleplayerContext game,
            String label,
            String still,
            int stillAt,
            Tick act) {
        while (game.getServer().computeOnServer(server -> server.overworld().getGameTime() % RIPPLE_EVERY) != 0) {
            context.waitTick();
        }
        film(context, game, label, act, stillAt);
        screenshot(context, still);
        film(context, game, label, tick -> act.run(tick + stillAt), NOISE_TICKS - stillAt);
        film(context, game, "", tick -> {}, BETWEEN_TICKS);
    }

    @FunctionalInterface
    private interface Tick {
        void run(int tick);
    }

    private void film(ClientGameTestContext context, TestSingleplayerContext game, String label, Tick act, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            int now = tick;
            game.getServer().runOnServer(server -> {
                act.run(now);
                server.getPlayerList().getPlayers().getFirst().sendOverlayMessage(Component.literal(label));
            });
            context.waitTick();
            if (tick % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
    }
}
