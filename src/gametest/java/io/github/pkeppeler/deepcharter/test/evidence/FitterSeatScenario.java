package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.FitterHud;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "fitter-seat" for #713: the pod screen with both seat buttons in either layout, the fitter's panel
 * idle, pressing and covering lava, the pilot's readout while a crewmate covers lava, and what a Badger's operator
 * reads as its pilot gets off. The four-seat pod is the test mod's, drawn as a Hauler: no pod of the game has the seat
 * yet.
 */
public class FitterSeatScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "fitter-seat";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            OpenGround.prepare(
                    context, two.server(), player -> player != two.mock().player(), (x, z) -> Blocks.STONE);
            aloneInTheFourSeats(context, two);
            aCrewmateCoversLava(context, two);
            theBadgersPilotGetsOff(context, two);
            onServer(two, (real, mate) -> real.stopRiding());
            lavaOverThePod(context, two);
            frame(context);
        }
    }

    private void aloneInTheFourSeats(ClientGameTestContext context, TwoPlayerServer two) {
        onServer(
                two,
                (real, mate) -> require(
                        real.startRiding(pod(real, OddPods.CREWED_TYPE), true, false), "boarding the four-seat pod"));
        awaitSeat(context, PodSeat.PILOT);
        onServer(two, (real, mate) -> require(PodMenu.open(real, podOf(real)).isEmpty(), "the pod's screen opens"));
        ClientWait.screen(context, PodScreen.class);
        cleanStill(context, "pod-screen-two-seats-427x240");
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(5); // tick-wait: the GUI takes the new window size on the next frame
        cleanStill(context, "pod-screen-two-seats-320x240");
        context.getInput().resizeWindow(854, 480);

        onServer(two, (real, mate) -> {
            real.closeContainer();
            PodSeats.swap(podOf(real), real, PodSeat.FITTER);
        });
        awaitSeat(context, PodSeat.FITTER);
        ClientWait.until(context, "the fitter's panel", FitterHud::shown);
        context.waitTicks(80); // tick-wait: vanilla's dismount line fades
        cleanStill(context, "fitter-panel-idle");

        onServer(two, (real, mate) -> {
            require(PodMenu.open(real, podOf(real)).isEmpty(), "the pod's screen opens");
            real.containerMenu.clickMenuButton(real, PodMenu.PRESS_BRICK);
            real.closeContainer();
        });
        ClientWait.until(
                context,
                "the fitter pressing",
                client -> client.gui.screen() == null
                        && PodPress.of(podOf(ClientSession.player(client))).made() >= 2);
        cleanStill(context, "fitter-panel-pressing");
        ClientWait.until(
                context,
                "the batch done",
                client -> !PodPress.of(podOf(ClientSession.player(client))).working());

        onServer(two, (real, mate) -> {
            PodLining.toggle(real);
            lavaBeside(podOf(real));
        });
        ClientWait.until(
                context,
                "the fitter covering lava",
                client -> PodFitter.of(podOf(ClientSession.player(client))).laying());
        cleanStill(context, "fitter-panel-covering");
        ClientWait.until(
                context,
                "the lava covered",
                client -> !PodFitter.of(podOf(ClientSession.player(client))).laying());
        onServer(two, (real, mate) -> {
            PodLining.toggle(real);
            PodSeats.swap(podOf(real), real, PodSeat.FITTER);
        });
        awaitSeat(context, PodSeat.PILOT);
    }

    /** Lava down the shaft on a fitter alone aboard, who reads the panel's line and the readout's. */
    private void lavaOverThePod(ClientGameTestContext context, TwoPlayerServer two) {
        onServer(two, (real, mate) -> {
            PodEntity pod = pod(real, OddPods.CREWED_TYPE);
            require(real.startRiding(pod, true, false), "boarding the four-seat pod");
        });
        awaitSeat(context, PodSeat.PILOT);
        context.waitTicks(10); // tick-wait: the pod comes to rest, or its pilot may not leave the controls
        onServer(two, (real, mate) -> {
            PodEntity pod = podOf(real);
            PodSeats.swap(pod, real, PodSeat.FITTER);
            PodLining.toggle(real);
            BlockPos over = pod.blockPosition().above(6);
            pod.level().setBlockAndUpdate(over, Blocks.LAVA.defaultBlockState());
        });
        awaitSeat(context, PodSeat.FITTER);
        ClientWait.until(
                context,
                "the lava over the pod said",
                client -> PodFitter.of(podOf(ClientSession.player(client))).above());
        cleanStill(context, "fitter-panel-lava-above");
    }

    private void aCrewmateCoversLava(ClientGameTestContext context, TwoPlayerServer two) {
        // The line of the player's own watch, which the stills are not of.
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
        onServer(two, (real, mate) -> {
            PodEntity pod = podOf(real);
            mate.getInventory().add(new ItemStack(SlagBrick.item(), 32));
            require(mate.startRiding(pod, true, false), "the crewmate should board");
            PodSeats.swap(pod, mate, PodSeat.FITTER);
            PodLining.toggle(mate);
        });
        ClientWait.until(
                context,
                "the pilot's readout saying that the fitter is on watch",
                client -> PodStatusHud.fitterLine(podOf(ClientSession.player(client)))
                        .isPresent());
        cleanStill(context, "pilot-readout-fitter-watches");
        onServer(two, (real, mate) -> lavaBeside(podOf(real)));
        ClientWait.until(
                context,
                "the fitter covering lava",
                client -> PodFitter.of(podOf(ClientSession.player(client))).shown());
        cleanStill(context, "pilot-readout-fitter-covers");
        onServer(two, (real, mate) -> {
            PodEntity pod = podOf(real);
            real.stopRiding();
            mate.stopRiding();
            pod.discard();
        });
    }

    private void theBadgersPilotGetsOff(ClientGameTestContext context, TwoPlayerServer two) {
        onServer(two, (real, mate) -> {
            PodEntity pod = pod(real, PodRegistry.BADGER);
            require(mate.startRiding(pod, true, false) && real.startRiding(pod, true, false), "both should board");
            PodSeats.swap(pod, real, PodSeat.OPERATOR);
        });
        awaitSeat(context, PodSeat.OPERATOR);
        context.waitTicks(80); // tick-wait: vanilla's dismount line fades
        onServer(two, (real, mate) -> mate.stopRiding());
        context.waitTicks(5); // tick-wait: the line comes on the pod's next tick
        cleanStill(context, "badger-nobody-flies");
    }

    /** A pod with a hopper, a press, spoil and brick, standing on the pad beside {@code owner}. */
    // seats-pod: the pad is open ground, where nothing is carved
    private static PodEntity pod(ServerPlayer owner, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, owner.level());
        pod.setPos(owner.position().add(4, 0, 4));
        owner.level().addFreshEntity(pod);
        MinecraftServer server = owner.level().getServer();
        for (ComponentTrack track : ComponentTrack.values()) {
            if (pod.chassis().takes(track)) {
                ScannerPods.fit(server, owner, pod, track, pod.chassis().cap(track));
            }
        }
        pod.setFuel(PodStats.of(pod).tankLitres());
        PodLining.modify(pod, state -> LiningStocks.state(40, 12, 0, false, false));
        return pod;
    }

    /** Lava in the ground along one side of {@code pod}, in the row under its feet, shut in by the rock. */
    private static void lavaBeside(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        for (int z = 0; z < foot.width(); z++) {
            pod.level()
                    .setBlock(
                            new BlockPos(foot.lowX() - 1, foot.feetY() - 1, foot.lowZ() + z),
                            Blocks.LAVA.defaultBlockState(),
                            Block.UPDATE_ALL);
        }
    }

    private static PodEntity podOf(Player rider) {
        return TestEntities.vehicle(rider, PodEntity.class);
    }

    /** Runs {@code step} on the server with the real client's player and the crewmate. */
    private static void onServer(TwoPlayerServer two, BiConsumer<ServerPlayer, ServerPlayer> step) {
        two.server().runOnServer(server -> {
            ServerPlayer mate = two.mock().player();
            ServerPlayer real = server.getPlayerList().getPlayers().stream()
                    .filter(player -> player != mate)
                    .findFirst()
                    .orElseThrow();
            step.accept(real, mate);
        });
    }

    private static void awaitSeat(ClientGameTestContext context, PodSeat seat) {
        ClientWait.until(
                context,
                "the client in the seat " + seat,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, ClientSession.player(client)).equals(Optional.of(seat)));
    }

    /** A still without the toasts, the chat and the transmission, which are not what it is of. */
    private void cleanStill(ClientGameTestContext context, String name) {
        context.runOnClient(client -> {
            TransmissionOverlay.dismiss();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
        context.waitTicks(1);
        resizedStill(context, name);
    }
}
