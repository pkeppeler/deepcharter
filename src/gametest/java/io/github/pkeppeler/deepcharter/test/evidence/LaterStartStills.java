package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Later starts (#2345) as a crew of four first sees them: the crew's lines, the pods in the bay, then the seat and the
 * screen of the pod the first player drives. Three scenarios share it, since a recording has five minutes.
 */
record LaterStartStills(EvidenceScenario scenario) {
    private static final Logger LOGGER = LoggerFactory.getLogger("LaterStart");

    private static final int CREW = 4;

    /** Ticks for which the camera is held still for the pods to be drawn: 5 s. */
    private static final int STILL_LOOKS = 100;

    /** The lines of the arrival of a player who reads one on what they have to get, or on the rock. */
    private static final int ARRIVAL_LINES = 4;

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
        long lit = System.nanoTime();
        server.runCommand("deepcharter start " + stage.getSerializedName());
        fittedOut(context, server, CREW);
        thePodsAreDrawn(context, stage, lit);
        context.waitTicks(20); // tick-wait: the lamps' light is worked out, sent and meshed before the still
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
            // Somebody of the crew is in a Mole still, and one more joins now. They are mocks and have no screen.
            MockPlayer inAMole = server.computeOnServer(running -> mocks.stream()
                    .filter(mock -> kitOf(running, mock).chassis().equals(Chassis.MOLE))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("nobody of the crew is in a Mole at " + stage)));
            chatOf(context, server, inAMole, "layer_3-chat-in-a-mole");
            MockPlayer late = server.computeOnServer(running -> joinAt(
                    running,
                    "Late",
                    Colony.placed(running).orElseThrow().center().above()));
            fittedOut(context, server, CREW + 1);
            chatOf(context, server, late, "layer_3-chat-late-joiner");
        }
        if (stage == Stage.LAYER_5) {
            // Theirs is a pod that does not take the drill its rock asks for.
            chatOf(context, server, mocks.getFirst(), "layer_5-chat-in-a-badger");
            chatOf(context, server, mocks.getLast(), "layer_5-chat-in-a-prospector");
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
        if (stage == Stage.LAYER_5) {
            theFlooredHall(context, server);
        }
    }

    /** Layer 4's hall, over the breach: the brick that a stage lays in the middle of its floor and of its ceiling. */
    private void theFlooredHall(ClientGameTestContext context, TestServerContext server) {
        ClientWait.until(
                context,
                "the shaft dug",
                () -> server.computeOnServer(running ->
                        StartData.get(running).started().orElseThrow().isDug()),
                () -> "still digging");
        BlockPos floor = server.computeOnServer(running -> OutpostData.get(running).all().stream()
                .filter(hall -> hall.layer() == PodSeals.FLOODED_LAYER)
                .findFirst()
                .orElseThrow()
                .centre());
        server.runOnServer(running -> {
            ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.teleportTo(floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 4.5);
        });
        ClientWait.arrived(context, server);
        ClientWait.worldDrawn(context);
        context.waitTicks(20); // tick-wait: the hall's lamps are lit, sent and meshed before the still
        context.getInput().lookAt(floor);
        frames(context, 10);
        scenario.screenshot(context, "layer_5-hall-floor");
        context.getInput().lookAt(floor.above(6));
        frames(context, 10);
        scenario.screenshot(context, "layer_5-hall-ceiling");
    }

    private static StageKits.Rig kitOf(MinecraftServer server, MockPlayer mock) {
        StartData.Started started = StartData.get(server).started().orElseThrow();
        return StageKits.rig(
                started.stage(),
                started.crew(),
                started.players().indexOf(mock.player().getUUID()) + 1);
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

    /**
     * Waits until the client draws a pod in the bay, and logs how long that is after the lines that speak of it. An
     * earlier recording once showed an empty bay: so first with the camera still, then with it turned a little, which
     * has the client look anew at what is in view. Fails when neither helps.
     */
    private static void thePodsAreDrawn(ClientGameTestContext context, Stage stage, long lit) {
        long told = System.nanoTime();
        int looks = 0;
        while (looks < STILL_LOOKS && !context.computeOnClient(LaterStartStills::drawsAPod)) {
            context.waitTick();
            looks++;
        }
        boolean turned = looks == STILL_LOOKS;
        if (turned) {
            context.runOnClient(client -> Objects.requireNonNull(client.player).turn(20, 0));
            ClientWait.until(context, "a pod in the bay drawn", LaterStartStills::drawsAPod);
        }
        long now = System.nanoTime();
        LOGGER.info(
                "[later-starts] {}: a pod is drawn {} ms after the command, {} ms and {} ticks after the lines{}",
                stage.getSerializedName(),
                (now - lit) / 1_000_000,
                (now - told) / 1_000_000,
                looks,
                turned ? ", and only once the camera turned" : "");
    }

    private static boolean drawsAPod(Minecraft client) {
        for (Entity entity : Objects.requireNonNull(client.level).entitiesForRendering()) {
            if (entity instanceof PodEntity
                    && client.levelRenderer.isSectionCompiledAndVisible(entity.blockPosition(), 1L)) {
                // drawn-ok: the pod's own section is compiled and visible
                return client.levelRenderer.hasRenderedAllSections();
            }
        }
        return false;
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
        ClientWait.worldDrawn(context);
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
        ClientWait.worldDrawn(context);
        frames(context, 10);
        scenario.screenshot(context, "layer_4-mouth-seat");
        // The shaft is as wide as the Badger's bore: it stands on the mouth until its pilot holds sprint (#2694).
        server.runOnServer(running -> best(running).setPos(mouth.getX() + 1, mouth.getY() + 1, mouth.getZ() + 1));
        frames(context, 5);
        context.getInput().holdKey(options -> options.keySprint);
        scenario.tickFrames(context, 80);
        context.getInput().releaseKey(options -> options.keySprint);
        server.runOnServer(running -> {
            Vec3 at = best(running).position();
            if (at.y > mouth.getY() - 6) {
                throw new AssertionError("the Badger should be well down the shaft, and is at " + at);
            }
            running.getPlayerList().getPlayers().getFirst().stopRiding();
        });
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
