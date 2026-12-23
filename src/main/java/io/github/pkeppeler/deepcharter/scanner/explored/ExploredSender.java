package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Sends one client its player's map while the view is open: every cube once in a session, the nearest first, and again
 * when it changes. Made anew at each login, as the client forgets the map when it disconnects.
 */
final class ExploredSender {
    /** With {@link ExploredMap#takeUnsent}'s limit, 640 KB a second: a full campaign's map takes about 15 s, once. */
    private static final int EVERY_TICKS = 4;

    private Optional<ExploredViewPayload> view = Optional.empty();
    private int readingsSent;

    void view(ExploredViewPayload now) {
        view = now.open() ? Optional.of(now) : Optional.empty();
    }

    void tick(ServerPlayer player, ExploredMap map) {
        if (view.isEmpty()
                || player.tickCount % EVERY_TICKS != 0
                || !(player.getVehicle() instanceof PodEntity pod)
                || !MapFeatures.of(pod).memory()
                || !ServerPlayNetworking.canSend(player, ExploredCubesPayload.TYPE)) {
            return;
        }
        map.startSending(player.level().dimension(), view.get().at());
        List<ExploredMap.Cube> cubes = map.takeUnsent(player.level().dimension());
        if (cubes.isEmpty()) {
            return;
        }
        List<Reading> readings = map.readingsFrom(readingsSent + 1);
        readingsSent += readings.size();
        ServerPlayNetworking.send(
                player,
                new ExploredCubesPayload(
                        player.level().dimension(),
                        readings,
                        cubes.stream()
                                .map(cube -> new ExploredCubesPayload.Cube(
                                        cube.section(), cube.packed().get()))
                                .toList()));
    }
}
