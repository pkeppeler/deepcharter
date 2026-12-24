package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;

/** Pods with every part their chassis takes, for what the pod screen looks like at its fullest (#2361). */
public final class FittedPods {
    /** Each pod a player opens the pod screen of. */
    public static final List<EntityType<PodEntity>> TYPES =
            List.of(PodRegistry.POD, PodRegistry.PROSPECTOR, PodRegistry.BADGER, PodRegistry.TUG);

    private static final int SPOIL = 30;
    private static final int BRICKS = 13;

    private FittedPods() {}

    /** What a failure or a still calls {@code type}: the Mole's own id is plain "pod". */
    public static String nameOf(EntityType<PodEntity> type) {
        return type == PodRegistry.POD ? "mole" : EntityType.getKey(type).getPath();
    }

    /**
     * Server only. Puts a pod of {@code type} beside {@code player}, owned by their charter, with each part the chassis
     * takes at the best tier it works at, and spoil and brick in its stores if it has a hopper.
     */
    // seats-pod: places a pod on the open ground beside the player, for a world where nothing is carved
    public static PodEntity beside(MinecraftServer server, ServerPlayer player, EntityType<PodEntity> type) {
        PodEntity pod = TestEntities.create(type, player.level());
        pod.setPos(player.position().add(3, 0, 0));
        player.level().addFreshEntity(pod);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (pod.chassis().takes(track)) {
                ScannerPods.fit(
                        server,
                        player,
                        pod,
                        track,
                        Math.min(track.maxTier(), pod.chassis().tierCap()));
            }
        }
        pod.setFuel(100f);
        if (PodLining.hasHopper(pod)) {
            PodLining.modify(pod, state -> LiningStocks.state(SPOIL, BRICKS, 0, false, false));
        }
        return pod;
    }

    /** Server only. Opens the pod screen of {@code pod} for {@code player}, or fails with why not. */
    public static void open(ServerPlayer player, PodEntity pod) {
        PodMenu.open(player, pod).ifPresent(refusal -> {
            throw new AssertionError("the pod screen should open: " + refusal.getString());
        });
    }
}
