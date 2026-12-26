package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hauler-seats" for #2550: what the pilot, the navigator and the operator of a Hauler see in first
 * person with the HUD on, while it drives and while it drills, so that a reviewer can tell whether the drill or the
 * frame hides what each has to see, and the same from a Badger, whose cab players know. Seats are boarding order: two
 * crewmates board before or after the player.
 */
public class HaulerSeatsScenario extends EvidenceScenario {
    private static final List<String> SEATS = List.of("pilot", "navigator", "operator");
    private static final Input DRIVE = new Input(true, false, false, false, false, false, false);
    private static final Input DRILL = new Input(false, false, false, false, false, false, true);
    private static final int LINE_TICKS = 80;
    /** Blocks along the pad between two seats' takes, so that each drives on whole ground. */
    private static final int APART = 20;

    @Override
    protected String name() {
        return "hauler-seats";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            OpenGround.prepare(context, singleplayer.getServer());
            Vec3 start = singleplayer
                    .getServer()
                    .computeOnServer(server -> player(server).position());
            List<MockPlayer> crew = singleplayer.getServer().computeOnServer(HaulerSeatsScenario::crew);
            for (int seat = 0; seat < SEATS.size(); seat++) {
                take(context, singleplayer, crew, PodRegistry.HAULER, seat, start.add(3, 0, 4 + APART * seat));
                take(context, singleplayer, crew, PodRegistry.BADGER, seat, start.add(11, 0, 4 + APART * seat));
            }
        }
    }

    private static List<MockPlayer> crew(MinecraftServer server) {
        ServerPlayer player = player(server);
        Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        List<MockPlayer> crew = new ArrayList<>();
        for (String name : List.of("MockOne", "MockTwo")) {
            MockPlayer mock = MockPlayers.join(server, name, player.level(), player.position());
            UUID id = mock.player().getUUID();
            if (Charters.apply(server, id, charter).isPresent()
                    || Charters.approve(server, player.getUUID(), id).isPresent()) {
                throw new AssertionError(name + " should join the charter");
            }
            crew.add(mock);
        }
        return crew;
    }

    private void take(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            List<MockPlayer> crew,
            EntityType<PodEntity> type,
            int seat,
            Vec3 at) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(type, player.level());
            pod.setPos(at);
            pod.setYRot(0f);
            player.level().addFreshEntity(pod); // arrived-ok: the player stands on the pad, whose chunks are forced
            for (ComponentTrack track : List.of(ComponentTrack.LIGHTS, ComponentTrack.SCANNER, ComponentTrack.ENGINE)) {
                ScannerPods.fit(server, player, pod, track, 2);
            }
            pod.setFuel(5f);
            List<ServerPlayer> order =
                    new ArrayList<>(crew.stream().map(MockPlayer::player).toList());
            order.add(seat, player);
            for (ServerPlayer rider : order) {
                if (!rider.startRiding(pod)) {
                    throw new AssertionError(rider.getScoreboardName() + " should board the pod");
                }
            }
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the player aboard as " + SEATS.get(seat),
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getId() == id);
        settle(context);
        String still = (type == PodRegistry.HAULER ? "hauler-" : "badger-") + SEATS.get(seat);
        act(context, singleplayer, crew, seat, DRIVE, still + "-driving");
        act(context, singleplayer, crew, seat, DRILL, still + "-drilling");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = podOnServer(server, id);
            pod.ejectPassengers();
            pod.discard();
        });
        context.waitTicks(5); // tick-wait: everybody stands on the pad again
    }

    private void act(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            List<MockPlayer> crew,
            int seat,
            Input input,
            String still) {
        boolean drives = input == DRIVE;
        if (seat == 0) {
            context.getInput().holdKey(options -> drives ? options.keyUp : options.keySprint);
        } else {
            singleplayer.getServer().runOnServer(server -> crew.getFirst().setInput(input));
        }
        context.runOnClient(client -> TransmissionOverlay.reset());
        for (int i = 0; i < 12; i++) {
            context.waitTicks(2); // tick-wait: the recording's pace
            frame(context);
        }
        // The first drive brings a transmission, which is no part of the seat.
        context.runOnClient(client -> TransmissionOverlay.reset());
        context.waitTick();
        screenshot(context, still);
        if (seat == 0) {
            context.getInput().releaseKey(options -> drives ? options.keyUp : options.keySprint);
        } else {
            singleplayer.getServer().runOnServer(server -> crew.getFirst().releaseInput());
        }
        context.waitTicks(20); // tick-wait: the pod comes to rest
    }

    /** Clears the screen of what is no part of the seat's view, twice: hiding the objective says so itself. */
    private static void settle(ClientGameTestContext context) {
        for (int pass = 0; pass < 2; pass++) {
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.hud.getChat().clearMessages(false);
                client.gui.toastManager().clear();
                StepToast.dismissShown();
                if (ObjectiveHud.shown(client).isPresent()) {
                    ObjectiveHud.toggle();
                }
            });
            context.waitTicks(LINE_TICKS); // tick-wait: the line fades and a slip slides out
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> !player.getScoreboardName().startsWith("Mock"))
                .findFirst()
                .orElseThrow();
    }
}
