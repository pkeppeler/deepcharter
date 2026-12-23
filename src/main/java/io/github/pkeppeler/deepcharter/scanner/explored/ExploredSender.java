package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Sends one client its player's map while the view is open: every cube once in a session, the nearest first, and again
 * when it changes. At most 32 KB go in a tick ({@link ExploredMap#takeUnsent}), 640 KB a second,
 * so the map never holds up the game's own packets for long. Made anew at each login, as the client forgets the map when it disconnects.
 */
final class ExploredSender {
    private Optional<ExploredViewPayload> view = Optional.empty();
    private int readingsSent;
    private boolean toldFilled;

    void view(ExploredViewPayload now) {
        view = now.open() ? Optional.of(now) : Optional.empty();
    }

    void tick(ServerPlayer player, ExploredMap map) {
        if (view.isEmpty()
                || !(player.getVehicle() instanceof PodEntity pod)
                || !MapFeatures.of(pod).memory()
                || !ServerPlayNetworking.canSend(player, ExploredCubesPayload.TYPE)) {
            return;
        }
        map.startSending(player.level().dimension(), view.get().at());
        ExploredMap.Batch batch = map.takeUnsent(player.level().dimension());
        // The first answer goes out even when it is empty: the client shows its map as loading until it hears that
        // there is no more.
        if (batch.cubes().isEmpty() && toldFilled) {
            return;
        }
        toldFilled = !batch.more();
        List<Reading> readings = map.readingsFrom(readingsSent + 1);
        readingsSent += readings.size();
        ServerPlayNetworking.send(
                player,
                new ExploredCubesPayload(
                        player.level().dimension(),
                        readings,
                        batch.cubes().stream()
                                .map(cube -> new ExploredCubesPayload.Cube(
                                        cube.section(), cube.packed().get()))
                                .toList(),
                        batch.more()));
    }
}
