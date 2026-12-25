package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hush-seat" for #920: the Hush from a pod's seat, at the shrine in the real Quiet. A Prospector
 * with a passive listener and a fossil sensor turns on the spot; the Hush comes down on it, shows on the scanner, holds
 * the pod, and lets it go when its pilot takes their hands off. A second player stands before the pod.
 */
public class HushSeatScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 5;
    private static final int LONGEST_TICKS = 800;
    private static final int LIGHT_RADIUS = 16;

    private Vec3 middle = Vec3.ZERO;
    private UUID badger = new UUID(0, 0);

    @Override
    protected String name() {
        return "hush-seat";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        MockPlayer[] mate = {null};
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            middle = game.getServer().computeOnServer(HushScenario::shrine);
            Vec3 place = middle.add(-1, 0, 9);
            HushScenario.look(game, place.add(0, 0, 3), middle);
            ClientWait.arrived(context, game.getServer());
            ClientWait.lightSettled(
                    context, game.getServer(), BadgerShrine.LAYER, (int) middle.x, (int) middle.z, LIGHT_RADIUS);
            context.waitTicks(60); // tick-wait: the shrine's chunks tick, and its wreck with them
            game.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                Charters.found(server, player.getUUID(), "Pell, Orrin and Dace");
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
                pod.setPos(place);
                pod.setYRot(180f);
                pod.setFuel(100f);
                player.level().addFreshEntity(pod);
                // SHORTCUT: the pod and its parts are set down, not bought.
                PodComponents.register(pod, charter);
                ScannerPods.fit(server, player, pod, 3);
                ScannerPods.fit(server, player, pod, ComponentTrack.LISTENER, 1);
                PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.FOSSIL_SENSOR, 1, charter));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the pilot should board");
                }
                mate[0] = MockPlayers.join(server, "Dace", player.level(), place.add(1.5, 0, -4.5));
                PodEntity wreck = player.level()
                        .getEntitiesOfClass(
                                PodEntity.class,
                                AABB.ofSize(middle, 8, 8, 8),
                                found -> found.chassis().equals(Chassis.BADGER))
                        .getFirst();
                badger = wreck.getUUID();
                // SHORTCUT: the wreck is half cut, and the Hush awake, as the crew's blows would have it.
                PodGrowth.set(wreck, new PodGrowth.State(20, true));
            });
            context.waitTicks(40); // tick-wait: the ride and the parts reach the client
            context.runOnClient(client -> {
                client.gui.hud.getChat().clearMessages(false);
                client.gui.toastManager().clear();
                ObjectiveHud.toggle();
                // The view the game gives every pilot as they board; the test client keeps its own until told.
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            context.waitTicks(80); // tick-wait: the line that says the objective is hidden fades
            pitch(context, -18);
            film(context, 40);
            screenshot(context, "hush-seat-1-under-the-skin");
            context.getInput().holdKey(options -> options.keyLeft);
            until(
                    context,
                    game,
                    "it comes down on the pod",
                    wreck -> lobe(wreck).depth() > 14);
            pitch(context, -30);
            film(context, 5);
            screenshot(context, "hush-seat-2-it-comes-down");
            until(
                    context,
                    game,
                    "it holds the pod",
                    wreck -> wreck.level().players().stream().anyMatch(Hush::isHeld));
            // At once: the pod turns on under the keys, and the view behind it with it, up against the wreck.
            film(context, 5);
            screenshot(context, "hush-seat-3-it-holds-the-pod");
            film(context, 15);
            context.getInput().releaseKey(options -> options.keyLeft);
            until(
                    context,
                    game,
                    "it lets go",
                    wreck -> wreck.level().players().stream().noneMatch(Hush::isHeld));
            film(context, 10);
            screenshot(context, "hush-seat-4-it-lets-go");
            film(context, 40);
            game.getServer()
                    .runOnServer(server -> Objects.requireNonNull(mate[0], "the second player joined")
                            .leave());
        }
    }

    private static HushShape.Lobe lobe(PodEntity wreck) {
        return Hush.lobe(wreck).orElse(HushShape.Lobe.NONE);
    }

    private static void pitch(ClientGameTestContext context, float degrees) {
        context.runOnClient(client -> Objects.requireNonNull(client.player, "the pilot is in the world")
                .setXRot(degrees));
        context.waitTicks(2); // tick-wait: the view follows
    }

    private void film(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            // The founding's transmissions would cover the view.
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            frame(context);
        }
    }

    private void until(
            ClientGameTestContext context, TestSingleplayerContext game, String what, Predicate<PodEntity> done) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            boolean there = game.getServer()
                    .computeOnServer(server -> done.test(TestEntities.require(
                            server.getPlayerList().getPlayers().getFirst().level(), badger, PodEntity.class)));
            if (there) {
                return;
            }
            film(context, TICKS_PER_FRAME);
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain: " + what);
    }
}
