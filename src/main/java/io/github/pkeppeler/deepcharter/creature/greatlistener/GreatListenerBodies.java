package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;

/**
 * Keeps a {@link GreatListenerBody} in each lair whose middle is loaded (#929): in the world's lair always, in any other
 * while it is awake there. One that is gone, by an unload or a command, is replaced and shows the same.
 */
public final class GreatListenerBodies {
    /** Ticks between two looks for one that sleeps. */
    private static final int LOOK_TICKS = 20;
    /** Rows over the floor to which its roof is looked for. */
    private static final int ROOF_MOST = 70;

    /** The bodies there are. Server thread only. */
    private static final Map<LairData.Lair, GreatListenerBody> BODIES = new HashMap<>();

    private GreatListenerBodies() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BODIES.clear());
    }

    /** One tick of {@code level}, in which it is awake in {@code fights}. */
    static void tick(ServerLevel level, List<GreatListenerFight> fights) {
        fights.forEach(fight -> show(level, fight.lair(), fight.pose()));
        if (level.getGameTime() % LOOK_TICKS != 0) {
            return;
        }
        Optional<LairData.Lair> own = LairData.lair(level.getServer())
                .filter(lair -> lair.middle().dimension().equals(level.dimension()));
        own.filter(lair -> isAsleep(lair, fights)).ifPresent(lair -> show(level, lair, GreatListenerPose.asleep(lair)));
        BODIES.entrySet().removeIf(entry -> {
            LairData.Lair lair = entry.getKey();
            boolean isOver = lair.middle().dimension().equals(level.dimension())
                    && isAsleep(lair, fights)
                    && own.filter(lair::equals).isEmpty();
            if (isOver) {
                entry.getValue().discard();
            }
            return isOver;
        });
    }

    private static boolean isAsleep(LairData.Lair lair, List<GreatListenerFight> fights) {
        return fights.stream().noneMatch(fight -> fight.lair().equals(lair));
    }

    private static void show(ServerLevel level, LairData.Lair lair, GreatListenerPose pose) {
        BlockPos middle = lair.middle().pos();
        if (!level.isPositionEntityTicking(middle)) {
            return;
        }
        GreatListenerBody body = BODIES.get(lair);
        if (body == null || body.isRemoved()) {
            body = CreatureRegistry.GREAT_LISTENER.create(level, EntitySpawnReason.EVENT);
            if (body == null) {
                return;
            }
            body.setPos(Vec3.atBottomCenterOf(middle).add(0, GreatListenerBody.UP, 0));
            body.hangFrom(roof(level, middle));
            body.show(pose);
            level.addFreshEntity(body);
            BODIES.put(lair, body);
        }
        body.show(pose);
    }

    /** The row of the rock over {@code middle} that it hangs from. */
    private static int roof(ServerLevel level, BlockPos middle) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int from = middle.getY() + (int) GreatListenerPose.HUB;
        for (int y = from; y < middle.getY() + ROOF_MOST; y++) {
            if (level.getBlockState(at.set(middle.getX(), y, middle.getZ())).isSolidRender()) {
                return y;
            }
        }
        return middle.getY() + ROOF_MOST;
    }

    /** The body in {@code lair}, if there is one now. */
    // test-seam: a test has a lair of its own, and takes its body away
    public static Optional<GreatListenerBody> in(LairData.Lair lair) {
        return Optional.ofNullable(BODIES.get(lair)).filter(body -> !body.isRemoved());
    }
}
