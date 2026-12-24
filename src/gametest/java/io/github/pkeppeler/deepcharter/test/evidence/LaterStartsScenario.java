package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Each later start (#2345) as a crew of four first sees it: the town, the pods in the bay and the crew's line, then the
 * screen of the pod the first player drives.
 */
public class LaterStartsScenario extends EvidenceScenario {
    private static final int CREW = 4;

    @Override
    protected String name() {
        return "later-starts";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        for (Stage stage : Stage.values()) {
            try (TestSingleplayerContext world = context.worldBuilder()
                    .setUseConsistentSettings(false)
                    .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                    .create()) {
                awaitWorld(context);
                show(context, world.getServer(), stage);
            }
        }
    }

    private void show(ClientGameTestContext context, TestServerContext server, Stage stage) {
        server.runOnServer(running -> {
            running.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
            BlockPos square = Colony.placed(running).orElseThrow().center().above();
            for (int number = 2; number <= CREW; number++) {
                MockPlayers.join(
                                running,
                                "Crew" + number,
                                running.overworld(),
                                Vec3.atBottomCenterOf(square.offset(number, 0, 0)))
                        .player()
                        .setGameMode(GameType.SURVIVAL);
            }
        });
        context.waitTicks(100); // tick-wait: the chunks round the new player draw
        server.runCommand("deepcharter start " + stage.getSerializedName());
        ClientWait.until(
                context,
                "the crew fitted out",
                () -> server.computeOnServer(running -> StartData.get(running)
                        .started()
                        .filter(started -> started.players().size() == CREW
                                && started.unfitted().isEmpty())
                        .isPresent()),
                () -> "still waiting");
        context.waitTicks(60); // tick-wait: the lamps' light is worked out, sent and meshed before the still
        for (int i = 0; i < 10; i++) {
            frame(context);
        }
        screenshot(context, stage.getSerializedName() + "-arrival");
        // The same place with the chat gone, turned to the pods it hides.
        BlockPos pods = server.computeOnServer(LaterStartsScenario::middleOfThePods);
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        context.getInput().lookAt(pods);
        for (int i = 0; i < 10; i++) {
            frame(context);
        }
        screenshot(context, stage.getSerializedName() + "-pods");
        // arrived-ok: a few blocks across the bay they stand by
        server.runOnServer(running -> {
            ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
            player.startRiding(best(running));
        });
        ClientWait.until(
                context, "the player aboard", client -> client.player != null && client.player.getVehicle() != null);
        context.waitTicks(20);
        screenshot(context, stage.getSerializedName() + "-seat");
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        still(context, stage.getSerializedName() + "-pod");
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private static BlockPos middleOfThePods(MinecraftServer server) {
        List<Vec3> at = pods(server).map(Entity::position).toList();
        return BlockPos.containing(
                at.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / at.size()).add(0, 1, 0));
    }

    private static Stream<PodEntity> pods(MinecraftServer server) {
        return HangarData.get(server)
                .held(StartData.get(server).started().orElseThrow().charter().orElseThrow())
                .stream()
                .flatMap(id -> Hangar.podOf(server, id).stream());
    }

    /** The biggest pod of the crew with the lowest serial: the first player's. */
    private static PodEntity best(MinecraftServer server) {
        return pods(server)
                .max(Comparator.comparingInt((PodEntity pod) -> pod.chassis().tierCap())
                        .thenComparing(
                                pod -> PodComponents.registration(pod)
                                        .orElseThrow()
                                        .serial(),
                                Comparator.reverseOrder()))
                .orElseThrow();
    }
}
