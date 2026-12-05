package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Says where to stop (#1880). The moment a pod comes to rest, everyone seated in it reads on the action bar which
 * terminals they can open from the seat, named left to right as the pilot sees them, and hears the confirm tone
 * ({@link TerminalEvents#IN_REACH}). On the service apron that names the pump, the processor and the repair station at
 * once, so a first-time pilot knows they are parked right without trying one; the brass stop line is hard to see from
 * the apron's mouth. The first cue after a player joins also says, in chat, how to open one.
 *
 * <p>A cue is not repeated while the pod stays near where it was given and the same terminals are in reach, so a pilot
 * nudging the pod in the bay is not told again. Nothing is saved: it is a look.
 */
public final class InReachCue {
    /** Ticks a pod must stand still before it counts as at rest: a pod rolling past a terminal is never cued. */
    static final int REST_TICKS = 5;
    /** Blocks a tick a pod may drift and still stand still. */
    private static final double STILL = 1e-3;
    /** Blocks a pod moves from where it was cued before the same terminals cue again. */
    private static final double RECUE_DISTANCE = 4.0;

    /** What the cue knows of each seated player. Server thread only. */
    private static final Map<UUID, Seated> SEATED = new HashMap<>();
    /** The players told, in chat, how to open a terminal from the seat since they joined. Server thread only. */
    private static final Set<UUID> TOLD = new HashSet<>();

    private static final class Seated {
        Vec3 last;
        int still;
        Set<BlockPos> cued = Set.of();
        Vec3 cuedAt = Vec3.ZERO;

        Seated(Vec3 at) {
            last = at;
        }
    }

    private InReachCue() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(InReachCue::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SEATED.clear();
            TOLD.clear();
        });
    }

    private static void tick(MinecraftServer server) {
        Set<UUID> online = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            online.add(player.getUUID());
            Optional<PodEntity> seat = SeatedTerminals.seat(player);
            if (seat.isEmpty()) {
                SEATED.remove(player.getUUID());
                continue;
            }
            tick(player, seat.get());
        }
        SEATED.keySet().retainAll(online);
        TOLD.retainAll(online);
    }

    private static void tick(ServerPlayer player, PodEntity pod) {
        Vec3 now = pod.position();
        Seated seated = SEATED.computeIfAbsent(player.getUUID(), id -> new Seated(now));
        boolean still = now.distanceToSqr(seated.last) < STILL * STILL && !pod.flying() && !pod.drilling();
        seated.last = now;
        seated.still = still ? seated.still + 1 : 0;
        if (!seated.cued.isEmpty() && now.distanceToSqr(seated.cuedAt) > RECUE_DISTANCE * RECUE_DISTANCE) {
            seated.cued = Set.of();
        }
        if (seated.still != REST_TICKS) {
            return;
        }
        List<BlockPos> inReach =
                SeatedTerminals.inReach(player, pod.getBoundingBox().inflate(TerminalTuning.DEFAULT.maxDistance()));
        Set<BlockPos> found = Set.copyOf(inReach);
        if (found.isEmpty() || found.equals(seated.cued)) {
            return;
        }
        seated.cued = found;
        seated.cuedAt = now;
        cue(player, pod, inReach);
    }

    private static void cue(ServerPlayer player, PodEntity pod, List<BlockPos> inReach) {
        List<Component> names = inReach.stream()
                .sorted(Comparator.comparingDouble(pos -> leftToRight(pod, pos)))
                .map(pos -> name(player, pos))
                .toList();
        player.sendOverlayMessage(Component.translatable(
                "message.deepcharter.terminal.in_reach", ComponentUtils.formatList(names, Component.literal(", "))));
        if (TOLD.add(player.getUUID())) {
            player.sendSystemMessage(
                    Component.translatable("message.deepcharter.terminal.in_reach.how", Component.keybind("key.use")));
        }
        TerminalEvents.IN_REACH.invoker().onInReach(player);
    }

    /** The bearing of {@code pos} from the pod, in degrees from dead ahead, negative to the pilot's left. */
    private static double leftToRight(PodEntity pod, BlockPos pos) {
        Vec3 to = Vec3.atCenterOf(pos).subtract(pod.position());
        return Mth.wrapDegrees(Mth.atan2(-to.x, to.z) * Mth.RAD_TO_DEG - pod.getYRot());
    }

    /** The short name of the terminal at {@code pos}, or its block's name for a type without one. */
    private static Component name(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal)) {
            return Component.empty();
        }
        TerminalType type = terminal.type();
        return Component.translatableWithFallback(
                "deepcharter.terminal.short." + type.id().getPath(),
                type.block().getName().getString());
    }
}
