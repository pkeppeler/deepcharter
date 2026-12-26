package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Comparator;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "wreck-locator-home" (#2573): a charter's wreck waits in the hangar, towed home, and a second one
 * of theirs lies lost 70 m east of the console. From a Mole across the bay the locator passes over the parked one and
 * reads the lost one. A second still shows the parked one on foot.
 */
public class WreckLocatorHomeScenario extends EvidenceScenario {
    /** Blocks east of the console, well past its reach. */
    private static final int LOST_EAST = 70;
    /** Light the parked wreck needs to be seen in its still. */
    private static final int LIT = 8;

    @Override
    protected String name() {
        return "wreck-locator-home";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                Charters.found(server, player.getUUID(), "Pell and Orrin");
                // The console lights and works, and so does the bay.
                TownPowers.switchOn(server);
                BlockPos console = Hangar.consolePos(server).orElseThrow();
                Vec3 stand = Vec3.atBottomCenterOf(console.west(2));
                player.teleportTo(server.overworld(), stand.x, stand.y, stand.z, Set.of(), 90f, 10f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            UUID[] parkedId = new UUID[1];
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
                BlockPos console = Hangar.consolePos(server).orElseThrow();

                PodEntity parked = TestEntities.create(PodRegistry.POD, server.overworld());
                parked.setPos(Hangar.freeSlot(server.overworld(), anchor, Chassis.MOLE)
                        .orElseThrow(() -> new AssertionError("no place for the parked wreck")));
                PodComponents.register(parked, charter);
                parked.setHull(0f);
                server.overworld().addFreshEntity(parked);
                parkedId[0] = parked.getUUID();

                PodEntity lost = TestEntities.create(PodRegistry.POD, server.overworld());
                lost.setPos(Vec3.atBottomCenterOf(console.east(LOST_EAST)));
                lost.setNoGravity(true);
                PodComponents.register(lost, charter);
                lost.setHull(0f);
                server.overworld().addFreshEntity(lost);

                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                // Across the bay from the parked one, so the view holds it whole.
                pod.setPos(Hangar.places(server.overworld(), anchor, Chassis.MOLE).stream()
                        .max(Comparator.comparingDouble((Vec3 place) -> place.distanceToSqr(parked.position())))
                        .orElseThrow(() -> new AssertionError("no place for the pilot's Mole")));
                Vec3 toParked = parked.position().subtract(pod.position());
                pod.setYRot((float) Math.toDegrees(Math.atan2(-toParked.x, toParked.z)));
                server.overworld().addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 1);
                ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 1);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the locator reading the lost wreck",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(reading -> reading.found() && reading.metresAcross() > LOST_EAST / 2)
                                    .orElse(false));
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                PodEntity pod = (PodEntity)
                        Objects.requireNonNull(ClientSession.player(client).getVehicle(), "the pilot rides a pod");
                ClientSession.player(client).setYRot(pod.getYRot());
            });
            for (int round = 0; round < 10; round++) {
                context.runOnClient(client -> TransmissionOverlay.reset());
                context.waitTicks(20);
            }
            context.runOnClient(client -> {
                client.gui.toastManager().clear();
                client.gui.hud.getChat().clearMessages(false);
                client.gui.hud.setOverlayMessage(Component.empty(), false);
            });
            for (int i = 0; i < 6; i++) {
                context.waitTicks(4);
                frame(context);
            }
            screenshot(context, "wreck-locator-parked-and-lost");
            // The parked one, on foot.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
                player.level()
                        .getEntitiesOfClass(
                                PodEntity.class, player.getBoundingBox().inflate(32), pod -> !Wrecks.isWreck(pod))
                        .forEach(PodEntity::discard);
                PodEntity parked = TestEntities.require(server.overworld(), parkedId[0], PodEntity.class);
                // The bay's own lamps leave the hull in shadow: an unseen light over it, for the still only.
                server.overworld()
                        .setBlock(parked.blockPosition().offset(2, 3, 0), Blocks.LIGHT.defaultBlockState(), 3);
                Vec3 eye = parked.position().add(5, 2, 0);
                player.teleportTo(server.overworld(), eye.x, eye.y - 1.6, eye.z, Set.of(), 90f, 15f, true);
                player.getAbilities().flying = true;
                player.setGameMode(GameType.SPECTATOR);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(40);
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            int light = singleplayer
                    .getServer()
                    .computeOnServer(server -> server.overworld()
                            .getBrightness(
                                    LightLayer.BLOCK,
                                    TestEntities.require(server.overworld(), parkedId[0], PodEntity.class)
                                            .blockPosition()
                                            .above()));
            if (light < LIT) {
                throw new AssertionError("the parked wreck is in the dark: light " + light);
            }
            screenshot(context, "wreck-locator-parked-by-the-console");
        }
    }
}
