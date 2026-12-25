package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;

/** The pods of the hangar's bay: the founding Mole as the world holds it, and a bay filled for a test. */
public final class HangarPods {
    /** Blocks east of the bay's middle where a pod stands that the bay has no room for: the game's own number. */
    private static final int BEFORE_BAY = 13;

    private HangarPods() {}

    /** The founding Mole, if the hangar names one and it is loaded; empty while its data is unreadable. */
    public static Optional<PodEntity> derelict(MinecraftServer server) {
        // entity-query: a test reads the founding Mole by the id the saved hangar names; a miss means it is not loaded
        return HangarData.readable(server)
                .flatMap(data -> data.state().derelict())
                .map(id -> server.overworld().getEntity(id))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
    }

    /**
     * Parks a Prospector of nobody's on every free place of the bay, or, {@code beforeTheDoor}, of the ground outside
     * it, and returns them in the order they were put there. The caller discards them.
     */
    // seats-pod: it stands pods in the bay with nobody aboard
    public static List<PodEntity> fill(MinecraftServer server, boolean beforeTheDoor) {
        ServerLevel level = server.overworld();
        BlockPos middle =
                Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow().east(beforeTheDoor ? BEFORE_BAY : 0);
        List<PodEntity> parked = new ArrayList<>();
        for (Optional<Vec3> free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR);
                free.isPresent();
                free = Hangar.freeSlot(level, middle, Chassis.PROSPECTOR)) {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level, EntitySpawnReason.TRIGGERED);
            pod.setPos(free.get());
            level.addFreshEntity(pod);
            parked.add(pod);
        }
        return parked;
    }
}
