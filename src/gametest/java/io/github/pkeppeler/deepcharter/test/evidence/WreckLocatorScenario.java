package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorHud;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorKeys;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "wreck-locator" (#1676): a pilot in a Mole with a scanner and a tier 1 wreck locator, in a room in
 * layer 1. The charter's own lost Mole lies in a pocket 17 blocks east, 18 north and 10 down. The panel beside the
 * scanner points to it (NE, 25 m across, DOWN 10 m); the locator's key folds the panel to its title and opens it again.
 * Then tier 2 (#2420), with nobody's wreck nearer and ore in its hold, then another crew's; the Badger's shrine
 * from 200 m; and the upgrade terminal's note at 320 x 240. With the wrecks gone the panel says there is no
 * signal.
 */
public class WreckLocatorScenario extends EvidenceScenario {
    private static final int X = 6100;
    private static final int Z = 6100;
    private static final int RADIUS = 5;
    private static final BlockPos WRECK = new BlockPos(17, -10, -18);
    private static final float FACING_NORTH = 180f;
    private static final float FACING_EAST = -90f;

    @Override
    protected String name() {
        return "wreck-locator";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(
                        one,
                        X - RADIUS,
                        X + RADIUS,
                        LAYER_ROOM_Y,
                        LAYER_ROOM_Y + 6,
                        Z - RADIUS,
                        Z + RADIUS,
                        Blocks.AIR);
                BlockPos lost = new BlockPos(X, LAYER_ROOM_Y, Z).offset(WRECK);
                RoomCarver.carve(
                        one,
                        lost.getX() - 2,
                        lost.getX() + 2,
                        lost.getY(),
                        lost.getY() + 3,
                        lost.getZ() - 2,
                        lost.getZ() + 2,
                        Blocks.AIR);
                for (int dx : new int[] {-RADIUS, RADIUS}) {
                    one.setBlock(new BlockPos(X + dx, LAYER_ROOM_Y + 3, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                }
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, LAYER_ROOM_Y, Z + 0.5, Set.of(), FACING_NORTH, 10f, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X + 0.5, LAYER_ROOM_Y, Z + 0.5);
                pod.setYRot(FACING_NORTH);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 1);
                ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 1);
                PodEntity wreck = TestEntities.create(PodRegistry.POD, one);
                BlockPos lost = new BlockPos(X, LAYER_ROOM_Y, Z).offset(WRECK);
                wreck.setPos(lost.getX() + 0.5, lost.getY(), lost.getZ() + 0.5);
                PodComponents.register(
                        wreck,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id());
                wreck.setHull(0f);
                one.addFreshEntity(wreck);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the locator pointing to the lost Mole",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(WreckLocator.Reading::found)
                                    .orElse(false));
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            settle(context);
            screenshot(context, "wreck-locator-open");

            context.getInput().pressKey(WreckLocatorKeys.TOGGLE);
            ClientWait.until(context, "the panel folded", client -> !WreckLocatorHud.expanded());
            settle(context);
            screenshot(context, "wreck-locator-folded");
            context.getInput().pressKey(WreckLocatorKeys.TOGGLE);
            ClientWait.until(context, "the panel open again", client -> WreckLocatorHud.expanded());
            frames(context);

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 2);
                PodEntity derelict = TestEntities.create(PodRegistry.POD, player.level());
                derelict.setPos(pod.getX() - 12, pod.getY() - 6, pod.getZ() + 8);
                derelict.setNoGravity(true);
                derelict.setHull(0f);
                player.level().addFreshEntity(derelict);
                for (OreType ore : List.of(OreType.GOLDIUM, OreType.SILVERIUM, OreType.IRONIUM)) {
                    derelict.cargo().tryAdd(derelict, HoldReason.MINED, OreRegistry.stack(ore));
                }
            });
            ClientWait.until(
                    context,
                    "tier 2 reading nobody's wreck and its hold",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(reading -> reading.whose() == WreckLocator.Whose.NOBODY
                                            && reading.hold().isPresent())
                                    .orElse(false));
            settle(context);
            screenshot(context, "wreck-locator-unowned-hold");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity theirs = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
                PodEntity mine = TestEntities.vehicle(player, PodEntity.class);
                theirs.setPos(mine.getX() + 6, mine.getY() - 4, mine.getZ());
                theirs.setNoGravity(true);
                UUID stranger = UUID.fromString("00000000-0000-0000-0000-000000002420");
                Charters.found(server, stranger, "The Other Crew");
                PodComponents.register(
                        theirs,
                        Charters.charterOfOrThrow(server, stranger)
                                .orElseThrow()
                                .id());
                theirs.setHull(0f);
                player.level().addFreshEntity(theirs);
            });
            awaitReading(context, "another crew's wreck", reading -> reading.whose() == WreckLocator.Whose.OTHER);
            settle(context);
            screenshot(context, "wreck-locator-other-crew");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.level()
                        .getEntitiesOfClass(
                                PodEntity.class, player.getBoundingBox().inflate(64), pod -> pod != player.getVehicle())
                        .forEach(PodEntity::discard);
            });
            ClientWait.until(
                    context,
                    "the locator finding nothing",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(reading -> !reading.found())
                                    .orElse(false));
            settle(context);
            screenshot(context, "wreck-locator-none");

            badger(context, singleplayer);
            terminalNote(context, singleplayer);
        }
    }

    /**
     * 200 m west of the Badger's shrine, which nobody has been to: the locator has it from the seed, its hold unknown.
     */
    private void badger(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos from = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel three = TestLayers.level(server, BadgerShrine.LAYER);
            Zones.Span quiet = Zones.span(TestLayers.band(three, BadgerShrine.LAYER), BadgerShrine.ZONE);
            return BadgerShrine.at(BadgerShrine.chunk(three.getSeed()), -200, quiet.low() + 20, 0);
        });
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel three = TestLayers.level(server, BadgerShrine.LAYER);
            RoomCarver.carve(
                    three,
                    from.getX() - RADIUS,
                    from.getX() + RADIUS,
                    from.getY(),
                    from.getY() + 6,
                    from.getZ() - RADIUS,
                    from.getZ() + RADIUS,
                    Blocks.AIR);
            three.setBlock(from.offset(RADIUS, 3, 0), Blocks.GLOWSTONE.defaultBlockState(), 3);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.teleportTo(
                    three, from.getX() + 0.5, from.getY(), from.getZ() + 0.5, Set.of(), FACING_EAST, 10f, true);
        });
        ClientWait.lightSettled(
                context, singleplayer.getServer(), BadgerShrine.LAYER, from.getX(), from.getZ(), RADIUS);
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
            pod.setYRot(FACING_EAST);
            pod.setNoGravity(true);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 1);
            ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 2);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod by the shrine");
            }
        });
        awaitReading(
                context,
                "the Badger at its shrine",
                reading -> reading.chassis().equals(Optional.of("badger")));
        settle(context);
        screenshot(context, "wreck-locator-badger");
    }

    /** The upgrade terminal's note on the locator, laid out as on the narrowest GUI, 320 x 240. */
    private void terminalNote(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        BlockPos terminal = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            TownPowers.switchOn(server);
            BlockPos at = player.blockPosition().relative(Direction.EAST, 2);
            TerminalBlock.place(
                    player.level(), at, TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(), 3);
            return at;
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the parked pod",
                client -> screen.upgrade().flatMap(view -> view.pod()).isPresent());
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.LOCATOR));
        context.runOnClient(client -> screen.resize(320, 240));
        context.clickScreenButton("LOCATOR  T2");
        ClientWait.until(
                context, "the locator's track", client -> UpgradeShown.isChosen(screen, ComponentTrack.LOCATOR));
        ClientWait.until(
                context, "the screen typed out", client -> screen.typewriter().done());
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(10);
        screenshot(context, "wreck-locator-terminal-note");
    }

    private static void awaitReading(
            ClientGameTestContext context, String what, Predicate<WreckLocator.Reading> wanted) {
        ClientWait.until(
                context,
                what,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && WreckLocator.reading(pod).map(wanted::test).orElse(false));
    }

    /**
     * Waits out the transmissions that boarding fires (each is cut short), then clears the toasts, the chat's wreck
     * report and the dismount hint, and records a few frames.
     */
    private void settle(ClientGameTestContext context) {
        for (int round = 0; round < 10; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20);
        }
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
        frames(context);
    }

    private void frames(ClientGameTestContext context) {
        for (int i = 0; i < 6; i++) {
            context.waitTicks(4);
            frame(context);
        }
    }
}
