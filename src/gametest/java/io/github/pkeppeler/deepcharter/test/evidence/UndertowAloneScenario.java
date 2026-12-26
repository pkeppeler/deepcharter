package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UndertowScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow-alone" (#922): one pilot in a Prospector in the real Basin, with dynamite, no navigator
 * and no sonar. First the silt before the pull with no lamp on the pod, then with a first lamp; then a whole round:
 * they let the water take them, set off a stick as they come near its mouth, and it throws them off. Set up by hand:
 * the pod, its parts and the sticks, and the waking.
 */
public class UndertowAloneScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int LONGEST_TICKS = 1200;
    private static final int LIGHT_RADIUS = 16;
    private static final double CHARGE_BLOCKS = 7;

    @Override
    protected String name() {
        return "undertow-alone";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 place = game.getServer()
                    .computeOnServer(server -> UndertowScene.place(TestLayers.level(server, Undertow.LAYER)));
            game.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        TestLayers.level(server, Undertow.LAYER),
                        place.x,
                        place.y,
                        place.z + 4,
                        Set.of(),
                        180f,
                        0f,
                        true);
            });
            ClientWait.arrived(context, game.getServer());
            ClientWait.lightSettled(
                    context, game.getServer(), Undertow.LAYER, (int) place.x, (int) place.z, LIGHT_RADIUS);
            game.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.getInventory().setItem(0, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE), 6));
                UndertowScene.pod(
                        TestLayers.level(server, Undertow.LAYER),
                        PodRegistry.PROSPECTOR,
                        place,
                        Map.of(ComponentTrack.HULL, 3, ComponentTrack.CONSOLE, 3),
                        player);
            });
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            PodChase.setAutomatic(true);
            try {
                context.runOnClient(client -> {
                    ObjectiveHud.toggle();
                    ClientSession.player(client).getInventory().setSelectedSlot(0);
                });
                context.waitTicks(100); // tick-wait: the join lines fade
                game.getServer()
                        .runOnServer(server ->
                                Undertow.wake(TestLayers.level(server, Undertow.LAYER), BlockPos.containing(place)));
                context.waitTicks(4); // tick-wait: its chat line arrives
                context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
                until(context, signs -> signs.does() == Does.DRIFTS && signs.seconds() == 1, false);
                context.waitTicks(12); // tick-wait: the silt of the last second is out
                screenshot(context, "undertow-alone-1-silt-with-no-lamp");
                game.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                    PodComponents.install(
                            pod,
                            ComponentItems.mint(
                                    server,
                                    ComponentTrack.LIGHTS,
                                    1,
                                    PodComponents.registration(pod)
                                            .orElseThrow()
                                            .owner()));
                });
                until(context, signs -> signs.does() == Does.PULLS, false);
                untilItLiesStillAgain(context);
                round(context, game);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    /** Through the first draw, which was only for the still: whenever it coils the pod, the drill key cuts it out. */
    private void untilItLiesStillAgain(ClientGameTestContext context) {
        Predicate<UndertowSigns.Signs> lies = signs -> signs.does() == Does.DRIFTS;
        Predicate<UndertowSigns.Signs> coils = signs -> signs.does() == Does.COILS;
        until(context, lies.or(coils), false);
        while (sees(context, coils)) {
            context.getInput().holdKey(options -> options.keySprint);
            until(context, coils.negate(), false);
            context.getInput().releaseKey(options -> options.keySprint);
            until(context, lies.or(coils), false);
        }
    }

    private static boolean sees(ClientGameTestContext context, Predicate<UndertowSigns.Signs> signs) {
        return context.computeOnClient(client -> client.player != null
                && client.player.getVehicle() instanceof PodEntity pod
                && signs.test(UndertowSigns.of(pod)));
    }

    private void round(ClientGameTestContext context, TestSingleplayerContext game) {
        film(context, 20);
        until(context, signs -> signs.does() == Does.DRIFTS && signs.seconds() == 1, true);
        film(context, 8);
        screenshot(context, "undertow-alone-2-silt-with-a-first-lamp");
        for (int tick = 0; !isNearMouth(game); tick += TICKS_PER_FRAME) {
            if (tick > LONGEST_TICKS) {
                throw new AssertionError("the water should have carried the pod to its mouth");
            }
            film(context, TICKS_PER_FRAME);
        }
        context.getInput().pressKey(options -> options.keyUse);
        until(context, signs -> signs.does() == Does.GATHERS, true);
        film(context, 8);
        screenshot(context, "undertow-alone-3-it-is-hurt");
        until(context, signs -> signs.does() == Does.THROWS, true);
        film(context, 8);
        screenshot(context, "undertow-alone-4-it-throws-the-water");
        until(context, signs -> signs.does() == Does.NOTHING, true);
        film(context, 20);
    }

    private static boolean isNearMouth(TestSingleplayerContext game) {
        return game.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = player.level();
            return Undertow.mouth(level, player.position())
                    .filter(at -> at.distanceTo(player.getRootVehicle().position()) < CHARGE_BLOCKS)
                    .isPresent();
        });
    }

    private void film(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            // The founding's transmissions would cover the view.
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
            frame(context);
        }
    }

    private void until(ClientGameTestContext context, Predicate<UndertowSigns.Signs> seen, boolean filmed) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            if (sees(context, seen)) {
                return;
            }
            if (filmed) {
                film(context, TICKS_PER_FRAME);
            } else {
                context.runOnClient(client -> TransmissionOverlay.reset());
                context.waitTicks(TICKS_PER_FRAME); // tick-wait: nothing to film yet
            }
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain");
    }
}
