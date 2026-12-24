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
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Later starts (#2345) as a crew of four first sees them: the crew's lines, the pods in the bay, then the seat and the
 * screen of the pod the first player drives. Two scenarios share it, since a recording has five minutes.
 */
record LaterStartStills(EvidenceScenario scenario) {
    private static final int CREW = 4;

    /** The lines of a player's arrival. */
    private static final int ARRIVAL_LINES = 3;

    void record(ClientGameTestContext context, Stage... stages) {
        for (Stage stage : stages) {
            try (TestSingleplayerContext world = context.worldBuilder()
                    .setUseConsistentSettings(false)
                    .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                    .create()) {
                EvidenceScenario.awaitWorld(context);
                show(context, world.getServer(), stage);
            }
        }
    }

    private void show(ClientGameTestContext context, TestServerContext server, Stage stage) {
        List<MockPlayer> mocks = new ArrayList<>();
        server.runOnServer(running -> {
            running.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL);
            BlockPos square = Colony.placed(running).orElseThrow().center().above();
            for (int number = 2; number <= CREW; number++) {
                mocks.add(joinAt(running, "Crew" + number, square.offset(number, 0, 0)));
            }
        });
        context.waitTicks(100); // tick-wait: the chunks round the new player draw
        server.runCommand("deepcharter start " + stage.getSerializedName());
        fittedOut(context, server, CREW);
        context.waitTicks(20); // tick-wait: the lamps' light is worked out and sent, which has the town meshed anew
        List<BlockPos> stand = server.computeOnServer(
                running -> pods(running).map(PodEntity::blockPosition).toList());
        // A pod is drawn only once the section it stands in is built, so an earlier still shows an empty bay.
        ClientWait.until(
                context,
                "the pods in the bay drawn",
                client -> client.levelRenderer.hasRenderedAllSections()
                        && stand.stream().anyMatch(at -> client.levelRenderer.isSectionCompiledAndVisible(at, 1L)));
        for (int i = 0; i < 10; i++) {
            scenario.frame(context);
        }
        scenario.screenshot(context, stage.getSerializedName() + "-arrival");
        // The same place with the chat gone, turned to the pods it hides.
        BlockPos pods = server.computeOnServer(LaterStartStills::middleOfThePods);
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        context.getInput().lookAt(pods);
        for (int i = 0; i < 10; i++) {
            scenario.frame(context);
        }
        scenario.screenshot(context, stage.getSerializedName() + "-pods");
        if (stage == Stage.LAYER_3) {
            // Player 3 of the crew is in a Mole still, and one more joins now. They are mocks and have no screen.
            chatOf(context, server, mocks.get(1), "layer_3-chat-in-a-mole");
            MockPlayer late = server.computeOnServer(running -> joinAt(
                    running,
                    "Late",
                    Colony.placed(running).orElseThrow().center().above()));
            fittedOut(context, server, CREW + 1);
            chatOf(context, server, late, "layer_3-chat-late-joiner");
        }
        if (stage == Stage.LAYER_4) {
            theMouth(context, server);
        }
        // arrived-ok: a few blocks across the bay they stand by
        server.runOnServer(running -> {
            ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
            player.startRiding(best(running));
        });
        ClientWait.until(
                context, "the player aboard", client -> client.player != null && client.player.getVehicle() != null);
        context.waitTicks(20);
        scenario.screenshot(context, stage.getSerializedName() + "-seat");
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        scenario.still(context, stage.getSerializedName() + "-pod");
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private static MockPlayer joinAt(MinecraftServer server, String name, BlockPos at) {
        MockPlayer mock = MockPlayers.join(server, name, server.overworld(), Vec3.atBottomCenterOf(at));
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static void fittedOut(ClientGameTestContext context, TestServerContext server, int players) {
        ClientWait.until(
                context,
                players + " players fitted out",
                () -> server.computeOnServer(running -> StartData.get(running)
                        .started()
                        .filter(started -> started.players().size() == players
                                && started.unfitted().isEmpty())
                        .isPresent()),
                () -> "still waiting");
    }

    /** The last lines that {@code mock} was sent, shown again in the one chat there is to see. */
    private void chatOf(ClientGameTestContext context, TestServerContext server, MockPlayer mock, String name) {
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        server.runOnServer(running -> {
            List<Component> chat = List.copyOf(mock.chatMessages());
            ServerPlayer host = running.getPlayerList().getPlayers().getFirst();
            chat.subList(chat.size() - ARRIVAL_LINES, chat.size()).forEach(host::sendSystemMessage);
        });
        context.waitTicks(5);
        scenario.screenshot(context, name);
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
    }

    /** The shaft's mouth on foot from the hangar's side, then from the Badger's seat, and the Badger going down it. */
    private void theMouth(ClientGameTestContext context, TestServerContext server) {
        ClientWait.until(
                context,
                "the shaft dug",
                () -> server.computeOnServer(running ->
                        StartData.get(running).started().orElseThrow().isDug()),
                () -> "still digging");
        BlockPos mouth = server.computeOnServer(running ->
                StartData.get(running).started().orElseThrow().shaft().orElseThrow());
        server.runOnServer(running -> running.getPlayerList()
                .getPlayers()
                .getFirst()
                .teleportTo(mouth.getX() + 2.5, mouth.getY() + 1, mouth.getZ() + 9.5));
        ClientWait.arrived(context, server);
        drawn(context);
        context.getInput().lookAt(mouth);
        frames(context, 10);
        scenario.screenshot(context, "layer_4-mouth");
        // arrived-ok: beside the mouth they stand at
        server.runOnServer(running -> {
            PodEntity pod = best(running);
            pod.setPos(mouth.getX() + 1, mouth.getY() + 1, mouth.getZ() + 6);
            pod.setYRot(180f);
            ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
            player.startRiding(pod);
        });
        ClientWait.until(
                context, "the player aboard", client -> client.player != null && client.player.getVehicle() != null);
        context.getInput().lookAt(mouth);
        drawn(context);
        frames(context, 10);
        scenario.screenshot(context, "layer_4-mouth-seat");
        server.runOnServer(running -> best(running).setPos(mouth.getX() + 1, mouth.getY() + 1, mouth.getZ() + 1));
        scenario.tickFrames(context, 80);
        server.runOnServer(running -> {
            running.getPlayerList().getPlayers().getFirst().stopRiding();
        });
    }

    private static void drawn(ClientGameTestContext context) {
        context.waitTicks(5);
        ClientWait.until(
                context, "every section in view drawn", client -> client.levelRenderer.hasRenderedAllSections());
    }

    private void frames(ClientGameTestContext context, int count) {
        for (int i = 0; i < count; i++) {
            scenario.frame(context);
        }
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
