package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.layer.BreachEffects;
import io.github.pkeppeler.deepcharter.client.layer.BreachHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.layer.AuthorisedArea;
import io.github.pkeppeler.deepcharter.layer.CheckpointPresence;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.test.mixin.CheckpointSitesAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/** Client GameTest: the altimeter string matches the depth maths, and a crossing in place shakes the HUD without a fade. */
public class BreachHudTest implements FabricClientGameTest {
    private static final double X = 2000.5;
    private static final double Z = 2000.5;
    /** Real ticks to wait for something that should take a handful. */
    private static final int PATIENCE = 200;

    /** Written out here, not read from Depth, so the test checks the maths rather than repeating it. */
    private static final int SEA_LEVEL = 63;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);

            assertFadeCoversPodHud(context, singleplayer);
            assertRumbleWithoutFade(context);

            // On the surface the altimeter reads sea level minus Y.
            assertAltimeter(
                    context,
                    "the surface",
                    client -> SEA_LEVEL - ClientSession.player(client).getBlockY());

            // Only below the authorised area is there a row under it.
            assertPast(context, "the surface", false);

            // Low in layer 1. The depth is the surface's formula (ADR 0059): sea level minus Y, in the one level.
            teleport(singleplayer, 1, 5);
            ClientWait.until(context, "the client in layer 1", client -> TestLayers.clientIsIn(client, 1));
            assertAltimeter(
                    context,
                    "layer 1",
                    client -> SEA_LEVEL - ClientSession.player(client).getBlockY());

            // A crossing: one block under the floor of layer 1, so it crosses on the next server tick. It is in place,
            // so the HUD shakes
            // and nothing fades.
            teleport(singleplayer, 1, -1);
            float peak = 0;
            boolean shook = false;
            int inLayerTwoFor = 0;
            for (int step = 0; step < PATIENCE && inLayerTwoFor <= BreachEffects.fadeTicks(); step++) {
                peak = Math.max(peak, context.computeOnClient(client -> BreachEffects.fadeAlpha(0f)));
                shook |= !context.computeOnClient(
                        client -> BreachEffects.jitter().equals(new BreachEffects.Offset(0, 0)));
                if (context.computeOnClient(client -> TestLayers.clientIsIn(client, 2))) {
                    inLayerTwoFor++;
                }
                context.waitTick();
            }
            if (inLayerTwoFor <= BreachEffects.fadeTicks()) {
                throw new AssertionError("The crossing should have put the client in layer 2");
            }
            if (peak > 0) {
                throw new AssertionError("A crossing in place should not fade, faded to " + peak);
            }
            if (!shook) {
                throw new AssertionError("A crossing in place should shake the HUD");
            }

            // 137 metres under the floor of layer 5, the last that the Company authorised.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(
                        TestLayers.level(server, 5), X, TestLayers.worldY(5, 0) - 137, Z, Set.of(), 0, 0, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.until(
                    context,
                    "the client past the authorised area",
                    client -> AuthorisedArea.metresPast(
                                    ClientLight.clientLevel(client),
                                    ClientSession.player(client).getBlockY())
                            == 137);
            assertPast(context, "the unbuilt depth", true);
            int past = context.computeOnClient(client ->
                    BreachHud.pastAuthorisedBox(client, 427, 240).orElseThrow().width());

            // In Checkpoint's hall it asks the crew to go on, and says how far past once they have left it.
            AtomicReference<Optional<BlockPos>> hall = new AtomicReference<>(Optional.empty());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                hall.set(Optional.ofNullable(CheckpointSitesAccess.deepcharter$middles()
                        .put(player.level().dimension(), player.blockPosition())));
            });
            ClientWait.until(
                    context,
                    "the client in Checkpoint's hall",
                    client -> CheckpointPresence.isInside(ClientSession.player(client)));
            assertPast(context, "Checkpoint's hall", true);
            context.takeScreenshot("checkpoint-please-proceed");
            context.runOnClient(client -> {
                int proceed = BreachHud.pastAuthorisedBox(client, 427, 240)
                        .orElseThrow()
                        .width();
                if (proceed >= past) {
                    throw new AssertionError("The row should read PLEASE PROCEED, is " + proceed + " wide");
                }
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                hall.get()
                        .ifPresentOrElse(
                                middle -> CheckpointSitesAccess.deepcharter$middles()
                                        .put(player.level().dimension(), middle),
                                () -> CheckpointSitesAccess.deepcharter$middles()
                                        .remove(player.level().dimension()));
            });
            ClientWait.until(
                    context,
                    "the client out of Checkpoint's hall",
                    client -> !CheckpointPresence.isInside(ClientSession.player(client)));

            // The same in a pod with a scanner, where the row hangs under the ribbon.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                // The unbuilt depth is rock: a shaft to hang and then fall in.
                BlockPos at = player.blockPosition();
                RoomCarver.carve(
                        player.level(),
                        at.getX() - 3,
                        at.getX() + 3,
                        at.getY() - 60,
                        at.getY() + 4,
                        at.getZ() - 3,
                        at.getZ() + 3,
                        Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 5, (int) X, (int) Z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setNoGravity(true);
                pod.setPos(player.position());
                player.level().addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, 1);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the cockpit up",
                    client -> CockpitHud.seated(client).isPresent());
            context.waitTicks(20);
            assertPast(context, "a pod in the unbuilt depth", true);
            context.takeScreenshot("past-authorised-cockpit");

            // A fall brings up the SINK plate in their place.
            singleplayer
                    .getServer()
                    .runOnServer(server -> Objects.requireNonNull(server.getPlayerList()
                                    .getPlayers()
                                    .getFirst()
                                    .getVehicle())
                            .setNoGravity(false));
            ClientWait.until(
                    context,
                    "the SINK plate",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && CockpitHud.sinkShown(pod));
            context.runOnClient(client -> {
                Optional<HudKeepClear.Rect> row = BreachHud.pastAuthorisedBox(client, 427, 240);
                if (row.isPresent()) {
                    throw new AssertionError("The authorised row should give way to the SINK plate, is " + row);
                }
            });

            // An operator has no gauges, and their own panel.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(player.level(), X, TestLayers.worldY(5, 0) - 137 - 60, Z, Set.of(), 0, 0, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                PodEntity badger = TestEntities.create(PodRegistry.BADGER, player.level());
                badger.setPos(player.position());
                badger.setOnGround(true);
                player.level().addFreshEntity(badger);
                if (!player.startRiding(badger) || PodSeats.swap(badger, player) != PodSeats.Swap.TO_LAUNCHER) {
                    throw new AssertionError("the player could not take the operator's seat");
                }
            });
            ClientWait.until(
                    context,
                    "the operator's seat",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodSeat.isOperator(pod, ClientSession.player(client)));
            context.waitTicks(20);
            assertPast(context, "the operator's seat", true);
            context.takeScreenshot("past-authorised-operator");
        }
    }

    /** A crossing inside one level (the campaign world) shakes the HUD and sounds, and never fades to black. */
    private static void assertRumbleWithoutFade(ClientGameTestContext context) {
        context.runOnClient(client -> BreachEffects.begin(false));
        boolean shook = false;
        float peak = 0;
        for (int step = 0; step <= BreachEffects.fadeTicks(); step++) {
            shook |= !context.computeOnClient(client -> BreachEffects.jitter().equals(new BreachEffects.Offset(0, 0)));
            peak = Math.max(peak, context.computeOnClient(client -> BreachEffects.fadeAlpha(0f)));
            context.waitTick();
        }
        context.runOnClient(client -> BreachEffects.reset());
        if (!shook) {
            throw new AssertionError("A crossing in place should still shake the HUD");
        }
        if (peak > 0) {
            throw new AssertionError("A crossing in place should not fade, faded to " + peak);
        }
    }

    /**
     * The fade is a full blackout, so it must draw over the pod readout (registered by another part of
     * the mod). The registry does not expose its order, so this looks at pixels: the Ribbon along the top
     * edge has lit gauge segments before the fade and nothing at its black plateau.
     */
    private static void assertFadeCoversPodHud(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        PodShellClientTest.mountFirstPlayer(singleplayer.getServer());
        ClientWait.until(
                context,
                "the client riding a pod",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        context.waitTicks(5);
        if (brightestInRibbon(context, context.takeScreenshot("breach-hud-before-fade")) < 200) {
            throw new AssertionError("The Ribbon should be visible before the fade, or this check proves nothing");
        }
        context.runOnClient(client -> BreachEffects.begin(true));
        ClientWait.until(context, "the breach fade complete", client -> BreachEffects.fadeAlpha(0f) >= 1f);
        int brightest = brightestInRibbon(context, context.takeScreenshot("breach-hud-fade-peak"));
        if (brightest > 8) {
            throw new AssertionError(
                    "The fade should black out the Ribbon, but a pixel of brightness " + brightest + " shows through");
        }
        context.runOnClient(client -> BreachEffects.reset());
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        ClientWait.until(
                context,
                "the player out of the pod",
                client -> ClientSession.player(client).getVehicle() == null);
    }

    /** The brightest colour channel in the screenshot where the Ribbon draws, along the top edge. */
    private static int brightestInRibbon(ClientGameTestContext context, Path screenshot) {
        int[] box = context.computeOnClient(client -> {
            Decal band = CockpitLook.current().ribbon().band();
            int scale = client.getWindow().getGuiScale();
            int left = band.left(client.getWindow().getGuiScaledWidth());
            int top = band.top(client.getWindow().getGuiScaledHeight());
            return new int[] {left * scale, top * scale, (left + band.width()) * scale, (top + band.height()) * scale};
        });
        try {
            BufferedImage image = ImageIO.read(screenshot.toFile());
            int brightest = 0;
            for (int x = box[0]; x < box[2]; x++) {
                for (int y = box[1]; y < box[3]; y++) {
                    int argb = image.getRGB(x, y);
                    brightest = Math.max(
                            brightest, Math.max((argb >> 16) & 0xFF, Math.max((argb >> 8) & 0xFF, argb & 0xFF)));
                }
            }
            return brightest;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Whether the row under the altimeter is there; where it is, it lies clear of the altimeter and in the GUI. */
    private static void assertPast(ClientGameTestContext context, String where, boolean shown) {
        context.runOnClient(client -> {
            for (int[] gui : new int[][] {{300, 200}, {320, 240}, {427, 240}, {960, 540}}) {
                Optional<HudKeepClear.Rect> row = BreachHud.pastAuthorisedBox(client, gui[0], gui[1]);
                if (row.isPresent() != shown) {
                    throw new AssertionError("The authorised row in " + where + " should be " + shown + ", is " + row);
                }
                row.ifPresent(box -> {
                    HudKeepClear.Rect altimeter =
                            BreachHud.altimeterBox(client, gui[0], gui[1]).orElseThrow();
                    if (box.overlaps(altimeter) || box.x() < 0 || box.right() > gui[0]) {
                        throw new AssertionError(box + " on " + altimeter + " in a GUI " + gui[0] + " wide");
                    }
                    for (HudKeepClear.Rect other : HudKeepClear.rects(client, gui[0], gui[1])) {
                        if (!List.of("altimeter", "past authorised").contains(other.what()) && box.overlaps(other)) {
                            throw new AssertionError(box + " on " + other + " in a GUI " + gui[0] + " wide");
                        }
                    }
                });
            }
        });
    }

    /** Teleports the real player into layer {@code layer} at height {@code y}. */
    private static void teleport(TestSingleplayerContext singleplayer, int layer, int y) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, layer);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.teleportTo(level, X, TestLayers.worldY(layer, y), Z, Set.of(), 0, 0, true);
        });
    }

    /**
     * The reading and the block Y it was made from are taken in one client call, so the player cannot
     * move between them.
     */
    private static void assertAltimeter(
            ClientGameTestContext context, String where, ToIntFunction<Minecraft> blocksDeep) {
        record Sample(String text, int blocks) {}
        Sample sample = context.computeOnClient(client -> new Sample(
                Altimeter.reading(
                                ClientLight.clientLevel(client),
                                ClientSession.player(client).getBlockY())
                        .getString(),
                blocksDeep.applyAsInt(client)));
        String expected = String.format(Locale.US, "%,d", -sample.blocks()) + " m";
        if (!sample.text().equals(expected)) {
            throw new AssertionError("Altimeter in " + where + " should read '" + expected + "' for " + sample.blocks()
                    + " blocks of depth, read '" + sample.text() + "'");
        }
    }
}
