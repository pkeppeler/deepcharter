package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Gives a pod a part that counts: the player's charter owns the pod, and the part is stamped with it. */
public final class ScannerPods {
    private ScannerPods() {}

    /** The map's parts, up to the crew map or the one before it, each after the one it works over. */
    public static List<ComponentTrack> mapParts(boolean crewMap) {
        List<ComponentTrack> parts = List.of(
                ComponentTrack.MAP_MEMORY,
                ComponentTrack.MAP_ABOVE,
                ComponentTrack.MAP_OUTLINES,
                ComponentTrack.MAP_CREW);
        return crewMap ? parts : parts.subList(0, parts.size() - 1);
    }

    /** Server only. Seats {@code player} in a new pod of the test with {@link #mapParts}. */
    public static PodEntity boardWithMap(GameTestHelper helper, ServerPlayer player, boolean crewMap) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 3.5));
        mapParts(crewMap).forEach(part -> fit(helper.getLevel().getServer(), player, pod, part, 1));
        player.stopRiding();
        Failures.expect(helper, player.startRiding(pod), "the player boards");
        return pod;
    }

    /** Server only. Founds a charter for {@code owner} if they have none, registers {@code pod} to it and installs a scanner of {@code tier} (1 or more). */
    public static void fit(MinecraftServer server, ServerPlayer owner, PodEntity pod, int tier) {
        fit(server, owner, pod, ComponentTrack.SCANNER, tier);
    }

    /**
     * Server only. Founds a charter for {@code owner} if they have none, registers {@code pod} to it if it has no owner yet, and installs a
     * part of {@code track} and {@code tier} (1 or more).
     */
    public static void fit(MinecraftServer server, ServerPlayer owner, PodEntity pod, ComponentTrack track, int tier) {
        if (Charters.charterOfOrThrow(server, owner.getUUID()).isEmpty()
                && Charters.found(server, owner.getUUID(), "Scanner " + owner.getScoreboardName())
                        .isPresent()) {
            throw new AssertionError("the player could not found a charter");
        }
        CharterId charter =
                Charters.charterOfOrThrow(server, owner.getUUID()).orElseThrow().id();
        if (PodComponents.registration(pod).isEmpty()) {
            PodComponents.register(pod, charter);
        }
        PodComponents.install(pod, ComponentItems.mint(server, track, tier, charter));
    }
}
