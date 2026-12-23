package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Sends one client its player's map while the view is open: every cube of the level the player is in once, the nearest
 * first, and again when it changes. The client holds one level, so all of it is sent again after a change of level. At
 * most 32 KB go in a tick ({@link ExploredMap#takeUnsent}), 640 KB a second, so the map never holds up the game's own
 * packets for long. Made anew at each login, as the client forgets the map when it disconnects.
 */
final class ExploredSender {
    private boolean open;
    private Optional<ResourceKey<Level>> sent = Optional.empty();
    private int readingsSent;
    private boolean toldFilled;

    void view(ExploredViewPayload now) {
        open = now.open();
    }

    void tick(ServerPlayer player, ExploredMap map) {
        if (open
                && player.getVehicle() instanceof PodEntity pod
                && MapFeatures.of(pod).memory()
                && ServerPlayNetworking.canSend(player, ExploredCubesPayload.TYPE)) {
            next(player.level().dimension(), player.blockPosition(), map)
                    .ifPresent(payload -> ServerPlayNetworking.send(player, payload));
        }
    }

    /** This tick's payload for a player at {@code at} in {@code level}, or empty when their client has it all. */
    Optional<ExploredCubesPayload> next(ResourceKey<Level> level, BlockPos at, ExploredMap map) {
        if (!sent.equals(Optional.of(level))) {
            sent = Optional.of(level);
            toldFilled = false;
            map.startSending(level, at);
        }
        ExploredMap.Batch batch = map.takeUnsent();
        // The first answer goes out even when it is empty: the client shows its map as loading until it hears that
        // there is no more.
        if (batch.cubes().isEmpty() && toldFilled) {
            return Optional.empty();
        }
        toldFilled = !batch.more();
        List<Reading> readings = map.readingsFrom(readingsSent + 1);
        readingsSent += readings.size();
        return Optional.of(new ExploredCubesPayload(
                level,
                readings,
                batch.cubes().stream()
                        .map(cube -> new ExploredCubesPayload.Cube(
                                cube.section(), cube.packed().get()))
                        .toList(),
                batch.more()));
    }
}
