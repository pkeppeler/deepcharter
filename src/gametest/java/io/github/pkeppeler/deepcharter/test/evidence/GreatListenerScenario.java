package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.GreatListenerCampaign;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Comparator;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "great-listener" (#929): the Great Listener in a lair of a campaign world, by its body alone. It
 * wakes, its legs come down, it strikes a decoy beside a person and one under a pod, a charge breaks a leg, a sonar
 * burst holds it, and it leaves. The log names the frames of each part, for a clip of each.
 */
public class GreatListenerScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger("GreatListenerScenario");

    /** Where most of it is seen from, over a mound at the edge of the floor, and what is looked at. */
    private static final Vec3 EDGE = new Vec3(-4, 5, 23);

    private static final Vec3 UP = new Vec3(0, 15, 0);
    /** A place that no foot stands on, where most of the noise is. */
    private static final Vec3 NOISE = new Vec3(4, 0, 13);

    private int frames;
    /** What rings, over and over: it breaks a decoy in four strikes. */
    private Vec3 noise = Vec3.ZERO;

    @Override
    protected String name() {
        return "great-listener";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(settings -> settings.setSeed(GreatListenerCampaign.SEED))
                .create()) {
            TestServerContext server = world.getServer();
            awaitWorld(context);
            server.runOnServer(running -> {
                ServerPlayer player = player(running);
                player.setGameMode(GameType.SURVIVAL);
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                Charters.found(running, player.getUUID(), "Lattice Hands");
            });
            LairData.Lair lair = GreatListenerCampaign.arrive(context, server);
            Vec3 middle = Vec3.atBottomCenterOf(lair.middle().pos());
            Vec3 edge = middle.add(EDGE);
            look(context, server, edge, middle.add(UP));
            setHudHidden(context, true);
            context.waitTicks(60); // tick-wait: what the camera newly looks at is built
            screenshot(context, "1-asleep");

            server.runOnServer(running -> GreatListener.wake(running.overworld(), lair));
            film(context, "wakes", 50, 2);
            screenshot(context, "2-awake");
            Vec3 decoy = middle.add(NOISE);
            decoy(server, decoy);
            film(context, "comes down and strikes", 75, 2);
            screenshot(context, "3-stands");

            strikeOnFoot(context, server, lair, decoy);
            strikeOverAPod(context, server, lair, middle);
            aCharge(context, server, lair, edge);
            aBurst(context, server, lair, middle);
            itLeaves(context, server, lair, middle);
        }
    }

    /** From where a person stands who is told to get away: in the ring of its claws, and then out of it. */
    private void strikeOnFoot(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, Vec3 decoy) {
        setHudHidden(context, false);
        look(context, server, decoy.add(1.5, 0, 1.5), decoy.add(-6, 3, -5));
        until(context, server, lair, false);
        until(context, server, lair, true);
        film(context, "a strike on foot", 14, 1);
        screenshot(context, "4-hangs-over-a-person");
        look(context, server, decoy.add(-11, 0, 1), decoy.add(0, 4, 0));
        film(context, "a strike on foot", 60, 1);
        look(context, server, decoy.add(1.5, 0, 1.5), decoy.add(-6, 3, -5));
        smallHang(context, server, lair, "4-hangs-over-a-person-320");
    }

    private void strikeOverAPod(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair, Vec3 middle) {
        Vec3 at = middle.add(NOISE).add(-6, 0, 1);
        server.runOnServer(running -> {
            ServerLevel level = running.overworld();
            DrawSources.removeDecoy(level, middle.add(NOISE));
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at);
            pod.setYRot(150f);
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            player(running).startRiding(pod);
        });
        decoy(server, at);
        ClientWait.until(
                context, "the pilot in the seat", client -> client.player != null && client.player.isPassenger());
        aim(context, middle.add(0, 2.5, 0));
        until(context, server, lair, false);
        until(context, server, lair, true);
        film(context, "a strike on a pod", 14, 1);
        screenshot(context, "5-hangs-over-a-pod");
        film(context, "a strike on a pod", 40, 1);
        // Back to where it was thrown from.
        server.runOnServer(running ->
                TestEntities.vehicle(player(running), PodEntity.class).setPos(at));
        smallHang(context, server, lair, "5-hangs-over-a-pod-320");
        server.runOnServer(running -> {
            PodEntity pod = TestEntities.vehicle(player(running), PodEntity.class);
            player(running).stopRiding();
            pod.discard();
            DrawSources.removeDecoy(running.overworld(), at);
        });
        decoy(server, middle.add(NOISE));
    }

    /** By hand on a lit node; it burns, breaks the leg, and that folds. */
    private void aCharge(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, Vec3 edge) {
        Vec3 middle = Vec3.atBottomCenterOf(lair.middle().pos());
        Vec3 node = node(context, server, lair);
        Vec3 out = middle.subtract(node).multiply(1, 0, 1).normalize();
        look(context, server, node.add(out.scale(3)).subtract(0, 2.5, 0), node);
        server.runOnServer(running -> player(running)
                .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE))));
        context.waitTicks(10); // tick-wait: the hand comes up with the charge
        screenshot(context, "6-a-lit-node");
        context.getInput().resizeWindow(640, 480);
        resizedStill(context, "6-a-lit-node-320");
        context.getInput().resizeWindow(854, 480);
        film(context, "a charge", 6, 2);
        context.getInput().pressKey(options -> options.keyUse);
        film(context, "a charge", 8, 2);
        look(context, server, edge, middle.add(0, 11, 0));
        film(context, "a charge", 6, 2);
        screenshot(context, "7-a-charge-burns");
        film(context, "a charge", 40, 2);
        screenshot(context, "8-a-leg-folded-the-rest-shut");
    }

    private void aBurst(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, Vec3 middle) {
        setHudHidden(context, true);
        // As a crew finds it that comes back: a blow shuts it to a burst until it has struck.
        again(context, server, lair, 0);
        look(context, server, middle.add(-2, 0, 17), middle.add(0, 9, 0));
        node(context, server, lair);
        film(context, "a burst", 8, 2);
        burst(server, middle);
        film(context, "a burst", 25, 2);
        screenshot(context, "9-held");
        film(context, "a burst", 40, 2);
    }

    private void itLeaves(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, Vec3 middle) {
        again(context, server, lair, 0.75f);
        look(context, server, middle.add(EDGE), middle.add(0, 19, 0));
        node(context, server, lair);
        server.runOnServer(running -> {
            // The last blow, by the hand of somebody who then goes to watch.
            Vec3 node = GreatListener.openNodes(running.overworld(), lair).getFirst();
            ServerPlayer player = player(running);
            Vec3 was = player.position();
            Vec3 feet = node.add(
                            middle.subtract(node).multiply(1, 0, 1).normalize().scale(2.5))
                    .subtract(0, 2.5, 0);
            Aim aim = Aim.from(feet.add(0, player.getEyeHeight(), 0), node);
            player.setPos(feet);
            player.setYRot(aim.yaw());
            player.setYHeadRot(aim.yaw());
            player.setXRot(aim.pitch());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE)));
            player.getMainHandItem().use(player.level(), player, InteractionHand.MAIN_HAND);
            player.setPos(was);
        });
        film(context, "it leaves", 60, 2);
        screenshot(context, "10-gone");
    }

    /** It wakes again, with nothing done but {@code driven} of the way. */
    private static void again(
            ClientGameTestContext context, TestServerContext server, LairData.Lair lair, float driven) {
        server.runOnServer(running -> {
            ServerPlayer player = player(running);
            GreatListener.forget(running.overworld(), lair);
            Charters.readableCharterOf(running, player.getUUID())
                    .ifPresent(charter ->
                            GreatListenerData.update(running, charter.id(), was -> new BossData.Record(driven, true)));
            GreatListener.rouse(running.overworld(), lair);
        });
        context.waitTicks(1); // tick-wait: it is awake from the next tick on
    }

    private static void burst(TestServerContext server, Vec3 middle) {
        server.runOnServer(running -> {
            ServerLevel level = running.overworld();
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod.setPos(middle);
            PodSonarBurst.BURST.invoker().onBurst(new SonarPing(pod, level, middle, 32, 32));
        });
    }

    /** Waits until a node is open, and answers the one that is farthest from the noise. */
    private Vec3 node(ClientGameTestContext context, TestServerContext server, LairData.Lair lair) {
        ClientWait.until(
                context,
                "a lit node",
                () -> server.computeOnServer(running -> {
                    ring(running);
                    return !GreatListener.openNodes(running.overworld(), lair).isEmpty();
                }),
                () -> "none");
        return server.computeOnServer(running -> GreatListener.openNodes(running.overworld(), lair)).stream()
                .max(Comparator.comparingDouble(noise::distanceToSqr))
                .orElseThrow();
    }

    private void decoy(TestServerContext server, Vec3 at) {
        noise = at;
        server.runOnServer(this::ring);
    }

    private void ring(MinecraftServer server) {
        ServerLevel level = server.overworld();
        if (!DrawSources.isSounding(level, noise)) {
            DrawSources.addDecoy(level, noise, 40, level.getGameTime() + 12_000);
        }
    }

    /** Waits until a leg hangs over a place, or none does. */
    private void until(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, boolean hangs) {
        ClientWait.until(
                context,
                hangs ? "a leg that hangs over a place" : "no leg that hangs over a place",
                () -> server.computeOnServer(running -> {
                    ring(running);
                    return hangs
                            != GreatListener.struckNext(running.overworld(), lair)
                                    .isEmpty();
                }),
                () -> "still waiting");
    }

    private void look(ClientGameTestContext context, TestServerContext server, Vec3 feet, Vec3 at) {
        server.runOnServer(running -> {
            ServerPlayer player = player(running);
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            Aim aim = Aim.from(feet.add(0, player.getEyeHeight(), 0), at);
            GreatListenerCampaign.to(running, feet, aim.yaw(), aim.pitch());
        });
        ClientWait.arrived(context, server);
        context.waitTicks(3); // tick-wait: the camera has caught up with the head
        quiet(context);
    }

    private static void aim(ClientGameTestContext context, Vec3 at) {
        context.runOnClient(client -> {
            if (client.player != null) {
                Aim aim = Aim.from(client.player.getEyePosition(), at);
                client.player.setYRot(aim.yaw());
                client.player.setXRot(aim.pitch());
            }
        });
        context.waitTicks(3); // tick-wait: the head turns to it
    }

    private void film(ClientGameTestContext context, String part, int count, int ticks) {
        LOGGER.info("EVIDENCE PART {}: frames {} to {}", part, frames + 1, frames + count);
        for (int i = 0; i < count; i++) {
            context.waitTicks(ticks);
            quiet(context);
            frame(context);
        }
        frames += count;
    }

    /** The still {@code name} of the next leg that hangs, at the smallest GUI, 320 x 240. */
    private void smallHang(ClientGameTestContext context, TestServerContext server, LairData.Lair lair, String name) {
        context.getInput().resizeWindow(640, 480);
        until(context, server, lair, false);
        until(context, server, lair, true);
        context.waitTicks(25); // tick-wait: it swings over the place, and hangs there for a while more
        quiet(context);
        resizedStill(context, name);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
    }

    /** Takes the radio and the slips of paper out of the picture. */
    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
