package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** The hangar's list of lost pods, for a test that cannot lose one in an older build. */
public final class TestLostPods {
    private TestLostPods() {}

    /** Does what a server start does in a world where the void took {@code charter}'s Badger. */
    public static void startWithALostBadger(MinecraftServer server, CharterId charter) {
        UUID pod = UUID.randomUUID();
        HangarData hangar = new HangarData();
        hangar.hold(charter, pod);
        LostPods lost = new LostPods();
        lost.put(new LostPods.Lost(pod, Chassis.BADGER, Optional.of("BADGER-0001"), 600, true));
        WorldData.swap(server)
                .with(HangarData.TYPE, hangar)
                .with(LostPods.TYPE, lost)
                .run(() -> WriteOff.started(server));
    }
}
