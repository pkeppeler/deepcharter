package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "operator-launcher-seat" (#923), all from the operator's seat of a Badger with a mock pilot and a
 * mock navigator aboard, in the shipped chase view: the panel with nothing loaded, with a charge ready and with a
 * shot refused, the first two at the narrowest GUI too; a flare and a decoy loaded and fired (#2469); then the clip,
 * dynamite fired down the hall while the pilot drives and turns, and a blasting charge into the Densestone at its
 * end.
 */
public class OperatorLauncherSeatScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 20;
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    private static final int CHAT_FADE_TICKS = 220;
    /** Ticks from a shot to past its blast: the flight, the 2 s fuse and a second of the hole. */
    private static final int SHOT_TICKS = 80;

    private static final int FRAMES_PER_TICK = 1;

    @Override
    protected String name() {
        return "operator-launcher-seat";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            MockPlayer[] navigator = {null};
            try {
                two.server().runOnServer(server -> {
                    LauncherScene.build(server.overworld());
                    Vec3 at = LauncherScene.beside();
                    navigator[0] = MockPlayers.join(server, "MockNavigator", server.overworld(), at);
                    two.mock().teleportTo(server.overworld(), at, 0f, 0f);
                    ServerPlayer real = real(server, two, navigator[0]);
                    LauncherScene.prepare(real);
                    real.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), 0f, 0f, true);
                });
                ClientWait.lightSettled(
                        context,
                        two.server(),
                        TestLayers.SURFACE,
                        LauncherScene.X,
                        LauncherScene.Z,
                        LauncherScene.HALF);
                ClientWait.arrived(context, two.server());
                PodChase.setAutomatic(true);
                EvidencePins.handsHidden = true;
                two.server()
                        .runOnServer(server -> LauncherScene.badger(
                                server.overworld(),
                                two.mock().player(),
                                navigator[0].player(),
                                real(server, two, navigator[0])));
                ClientWait.until(
                        context,
                        "the client at the launcher",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && PodSeat.isOperator(pod, client.player));
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the stills
                context.runOnClient(client -> client.gui.toastManager().clear());
                aim(context, LauncherScene.floor(3, 16));
                still(context, "operator-panel-nothing-loaded");

                load(two, navigator[0], Consumable.DYNAMITE, 8);
                awaitLoaded(context, Consumable.DYNAMITE);
                aim(context, LauncherScene.floor(3, 16));
                still(context, "operator-panel-ready");
                narrowStill(context, "operator-panel-ready-320x240", LauncherScene.floor(3, 16));
                aim(context, LauncherScene.floor(1, 1));
                still(context, "operator-panel-too-close");
                narrowStill(context, "operator-panel-too-close-320x240", LauncherScene.floor(1, 1));

                // The flare and decoy rounds (#2469): loaded, fired, and where they lie.
                for (Consumable round : List.of(Consumable.THROWN_FLARE, Consumable.THROWN_DECOY)) {
                    String what = round == Consumable.THROWN_FLARE ? "flare" : "decoy";
                    load(two, navigator[0], round, 3);
                    awaitLoaded(context, round);
                    aim(context, LauncherScene.floor(3, 14));
                    still(context, "operator-panel-" + what);
                    narrowStill(context, "operator-panel-" + what + "-320x240", LauncherScene.floor(3, 14));
                    aim(context, LauncherScene.floor(3, 14));
                    context.getInput().pressKey(options -> options.keyUse);
                    framesWithinTicks(context, 40, FRAMES_PER_TICK);
                    screenshot(context, "operator-" + what + "-fired");
                }

                // The clip: the pilot drives down the hall and swings the pod while the operator holds the mark.
                aim(context, LauncherScene.floor(4, 20));
                two.mock().setInput(Inputs.FORWARD_LEFT);
                framesWithinTicks(context, 8, FRAMES_PER_TICK);
                context.getInput().pressKey(options -> options.keyUse);
                two.mock().setInput(Inputs.RIGHT);
                framesWithinTicks(context, 10, FRAMES_PER_TICK);
                two.mock().releaseInput();
                framesWithinTicks(context, SHOT_TICKS, FRAMES_PER_TICK);

                load(two, navigator[0], Consumable.BLASTING_CHARGE, 4);
                awaitLoaded(context, Consumable.BLASTING_CHARGE);
                aim(context, LauncherScene.overDensestone());
                framesWithinTicks(context, 10, FRAMES_PER_TICK);
                context.getInput().pressKey(options -> options.keyUse);
                framesWithinTicks(context, SHOT_TICKS, FRAMES_PER_TICK);
                screenshot(context, "operator-densestone-bored-at-range");
            } finally {
                PodChase.setAutomatic(false);
                EvidencePins.reset();
                two.server().runOnServer(server -> {
                    if (navigator[0] != null) {
                        navigator[0].leave();
                    }
                });
            }
        }
    }

    /** The panel with the view on {@code target}, at the narrowest GUI. */
    private void narrowStill(ClientGameTestContext context, String name, Vec3 target) {
        context.getInput().resizeWindow(640, 480);
        try {
            aim(context, target);
            resizedStill(context, name);
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
    }

    private static void load(TwoPlayerServer two, MockPlayer navigator, Consumable charge, int count) {
        two.server()
                .runOnServer(server -> real(server, two, navigator)
                        .getInventory()
                        .setItem(0, new ItemStack(RepairRegistry.item(charge), count)));
    }

    private static void awaitLoaded(ClientGameTestContext context, Consumable charge) {
        ClientWait.until(
                context,
                charge + " in the client's hand",
                client -> OperatorHud.reading(client)
                        .flatMap(OperatorHud.Reading::charge)
                        .filter(held -> held == charge)
                        .isPresent());
    }

    private static void aim(ClientGameTestContext context, Vec3 target) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            float[] look = LauncherScene.look(player.getEyePosition(), target);
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the look reaches the server and the camera
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two, MockPlayer other) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player() && player != other.player())
                .findFirst()
                .orElseThrow();
    }
}
