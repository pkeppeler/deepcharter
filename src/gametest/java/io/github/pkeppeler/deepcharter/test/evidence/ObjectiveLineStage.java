package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** How the two objective-line scenarios stage and take their stills, in one world of one player. */
record ObjectiveLineStage(
        ClientGameTestContext context,
        TestSingleplayerContext singleplayer,
        Runnable frame,
        Consumer<String> screenshot) {
    static final int SETTLE_TICKS = 40;
    static final int FRAME_EVERY = 4;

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
