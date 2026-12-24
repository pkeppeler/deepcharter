package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** How the objective-line scenarios stage and take their stills, in one world of one player. */
record ObjectiveLineStage(
        ClientGameTestContext context,
        TestSingleplayerContext singleplayer,
        Runnable frame,
        Consumer<String> screenshot) {
    static final int SETTLE_TICKS = 40;
    private static final int FRAME_EVERY = 4;
    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 480;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;

    void watch(int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTicks(1); // tick-wait: a frame each few ticks of what happens
            if (tick % FRAME_EVERY == 0) {
                frame.run();
            }
        }
    }

    /** A still with nothing over the line: no transmission, no popup. */
    void shot(String name) {
        watch(SETTLE_TICKS);
        clear();
        watch(FRAME_EVERY * 2);
        screenshot.accept(name);
    }

    /** A still of the view from {@code feet}. */
    void still(Vec3 feet, float yaw, String name) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), yaw, 0f, true));
        watch(SETTLE_TICKS);
        // A message queued behind another would cover the view the still is of.
        clear();
        watch(SETTLE_TICKS);
        screenshot.accept(name);
    }

    void clear() {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    BlockPos anchor(ColonyAnchor anchor) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Colony.anchor(server, anchor).orElseThrow());
    }

    /** The window at its 320-wide GUI, until {@link #restoreWindow}. */
    void narrowWindow() {
        resize(SMALL_WIDTH, SMALL_HEIGHT);
    }

    void restoreWindow() {
        resize(WINDOW_WIDTH, WINDOW_HEIGHT);
    }

    private void resize(int width, int height) {
        context.getInput().resizeWindow(width, height);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the new size
    }

    /** Puts the fuse in the breaker and waits for the town to light. */
    void powerTown() {
        singleplayer.getServer().runOnServer(server -> {
            if (!Terminals.powerOn(server.getPlayerList().getPlayers().getFirst())) {
                throw new AssertionError("the power should go on");
            }
        });
        context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
    }

    /** The middle of the dig yard, {@code up} blocks over its ground. */
    Vec3 digGround(int up) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above(up)));
    }

    /** Off the pod, which stays where it is. */
    void stand() {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
    }

    /** Ticks each of {@code steps} for the player's charter, as doing them would. */
    void done(String... steps) {
        singleplayer.getServer().runOnServer(server -> {
            Charter charter = charter(server);
            for (String step : steps) {
                HandbookProgressData.get(server)
                        .complete(
                                charter.id(), Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + step));
            }
        });
    }

    /** Founds the player's charter. The test pack's sample chapter is no step of the game's. */
    void found() {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (Charters.found(server, player.getUUID(), "First Dig Charter").isPresent()) {
                throw new AssertionError("founding the charter should succeed");
            }
            HandbookChapters.all(server).stream()
                    .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .forEach(entry -> HandbookProgressData.get(server)
                            .complete(charter(server).id(), entry.id()));
        });
    }

    static Charter charter(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        return Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
    }

    static PodEntity mole(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        return Hangar.podOf(
                        server,
                        HangarData.get(server)
                                .slotOf(player.getUUID())
                                .orElseThrow()
                                .pod())
                .orElseThrow();
    }
}
