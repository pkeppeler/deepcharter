package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** WIP: log-only. */
public final class TownBayGuard implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(TownBayGuard.class);
    private static final Identifier LAST = Identifier.fromNamespaceAndPath("deepcharter-test", "town_bay_guard");

    private record Issue(String player) {}

    private static final Map<UUID, GameTestInfo> MADE_BY = new HashMap<>();
    private static final Map<UUID, Issue> ISSUED = new HashMap<>();
    private static final Set<String> SAID = new HashSet<>();
    private static final Map<String, Integer> TICKS = new HashMap<>();
    private static @Nullable GameTestInfo ticking;
    private static long nanos;
    private static long ticks;

    @Override
    public void onInitialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            GameTestInfo test = ticking;
            if (test != null && entity instanceof PodEntity) {
                MADE_BY.putIfAbsent(entity.getUUID(), test);
            }
        });
        HangarEvents.ISSUED.register((server, owner, pod) -> {
            if (ticking == null) {
                ISSUED.put(pod.getUUID(), new Issue(owner.getName().getString()));
                GameTestInfo test = MockPlayers.testOf(owner.getUUID());
                if (test != null) {
                    MADE_BY.putIfAbsent(pod.getUUID(), test);
                }
            }
        });
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        ServerTickEvents.END_SERVER_TICK.register(LAST, server -> {
            if (server instanceof GameTestServer) {
                long start = System.nanoTime();
                check(server);
                nanos += System.nanoTime() - start;
                ticks++;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOGGER.info("[town-bay] cost {} ns a tick over {} ticks", nanos / Math.max(1, ticks), ticks);
            TICKS.forEach((what, n) -> LOGGER.info("[town-bay] total {} ticks: {}", n, what));
        });
    }

    public static void enter(GameTestInfo info) {
        ticking = info;
    }

    public static void exit() {
        ticking = null;
    }

    private static void check(MinecraftServer server) {
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return;
        }
        AABB near = new AABB(anchor.get()).inflate(HangarTuning.DEFAULT.bayRadius() + 4);
        List<PodEntity> pods =
                server.overworld().getEntitiesOfClass(PodEntity.class, near, pod -> Hangar.inBay(server, pod));
        Optional<UUID> derelict =
                HangarData.readable(server).flatMap(data -> data.state().derelict());
        for (PodEntity pod : pods) {
            if (derelict.equals(Optional.of(pod.getUUID()))) {
                continue;
            }
            GameTestInfo test = MADE_BY.get(pod.getUUID());
            Issue issue = ISSUED.get(pod.getUUID());
            String owner = PodComponents.registration(pod)
                    .flatMap(reg -> Charters.readableFind(server, reg.owner()))
                    .map(Charter::name)
                    .orElse("nobody");
            String what = (test == null
                            ? "NOBODY"
                            : (test.isDone() ? (test.hasFailed() ? "FAILED " : "LEFT ") : "KEEPS ") + test.id()
                                    + " env "
                                    + test.getTestHolder()
                                            .value()
                                            .batch()
                                            .unwrapKey()
                                            .orElseThrow()
                                            .identifier())
                    + " issued " + (issue == null ? "-" : issue.player());
            TICKS.merge(what, 1, Integer::sum);
            if (SAID.add(what + pod.getUUID())) {
                LOGGER.info(
                        "[town-bay] {} | {} {} at {} owner {} test tick {}",
                        what,
                        pod.chassis(),
                        pod.getUUID(),
                        pod.position(),
                        owner,
                        test == null ? -1 : test.getTick());
            }
        }
    }
}
