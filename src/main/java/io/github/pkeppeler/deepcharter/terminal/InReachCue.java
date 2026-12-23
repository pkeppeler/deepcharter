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
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Says where to stop (#1880). The moment a pod comes to rest, everyone seated in it reads on the action bar which
 * terminals they can open from the seat ({@link SeatedTerminals#openable}), named left to right as the pilot sees them.
 * On the service apron's stop line that names the pump, the processor, the upgrade terminal and the repair station at
 * once, with the confirm tone ({@link TerminalEvents#IN_REACH}), so a first-time pilot knows they are parked right
 * without trying one; the brass stop line is hard to see from the apron's mouth.
 *
 * <p>A stop short of that reads as short: when a terminal the pilot can see stands near but out of reach, the line
 * names it after the ones in reach, to drive closer to, and no tone plays. The first cue after a player joins also
 * says, in chat, how to open one. A terminal with no power is never named: with nothing in reach that runs, the line
 * says where the fuse goes, with no tone.
 *
 * <p>A cue is not repeated while the pod stays near where it was given and the same terminals are in reach and near, so
 * a pilot nudging the pod in the bay is not told again. Leaving the seat forgets it, so sitting back down cues again.
 * Nothing is saved: it is a look.
 */
public final class InReachCue {
    /** Ticks a pod must stand still before it counts as at rest: a pod rolling past a terminal is never cued. */
    private static final int REST_TICKS = 5;
    /**
     * Ticks between looks while a pod rests with nothing cued yet, so a terminal that loads, or is set down, beside a
     * resting pod is still named without the pod moving.
     */
    private static final int LOOK_AGAIN_TICKS = 10;
    /** Blocks a tick a pod may drift and still stand still. */
    private static final double STILL = 1e-3;
    /** Blocks a pod moves from where it was cued before the same terminals cue again. */
    private static final double RECUE_DISTANCE = 4.0;
    /** How far past reach, in reaches from the hull, a terminal in sight counts as near: one to drive closer to. */
    private static final double NEAR_REACHES = 2.0;

    /** What the cue knows of each seated player. Server thread only. */
    private static final Map<UUID, Seated> SEATED = new HashMap<>();
    /** The players told, in chat, how to open a terminal from the seat since they joined. Server thread only. */
    private static final Set<UUID> TOLD = new HashSet<>();

    /** The terminals a cue named: those in reach, and those near but out of it. */
    private record Named(Set<BlockPos> inReach, Set<BlockPos> closer, Set<BlockPos> dead) {
        static final Named NONE = new Named(Set.of(), Set.of(), Set.of());
    }

    private static final class Seated {
        final ResourceKey<Level> level;
        Vec3 last;
        int still;
        /** Whether this rest has been looked at and cued, or found already cued: no more looks until the pod moves. */
        boolean done;

        Named cued = Named.NONE;
        Vec3 cuedAt = Vec3.ZERO;

        Seated(ResourceKey<Level> level, Vec3 at) {
            this.level = level;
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
        ResourceKey<Level> level = pod.level().dimension();
        Seated seated = SEATED.get(player.getUUID());
        if (seated == null || !seated.level.equals(level)) {
            seated = new Seated(level, now);
            SEATED.put(player.getUUID(), seated);
        }
        boolean still = now.distanceToSqr(seated.last) < STILL * STILL && !pod.flying() && !pod.drilling();
        seated.last = now;
        seated.still = still ? seated.still + 1 : 0;
        if (seated.still == 0) {
            seated.done = false;
        }
        if (now.distanceToSqr(seated.cuedAt) > RECUE_DISTANCE * RECUE_DISTANCE) {
            seated.cued = Named.NONE;
        }
        if (seated.done || seated.still < REST_TICKS || (seated.still - REST_TICKS) % LOOK_AGAIN_TICKS != 0) {
            return;
        }
        List<BlockPos> inReach = SeatedTerminals.openable(player, pod);
        if (inReach.isEmpty()) {
            return;
        }
        List<BlockPos> serving = serving(player, inReach);
        List<BlockPos> closer = serving.isEmpty() ? List.of() : serving(player, closer(player, pod));
        Named found = serving.isEmpty()
                ? new Named(Set.of(), Set.of(), Set.copyOf(inReach))
                : new Named(Set.copyOf(serving), Set.copyOf(closer), Set.of());
        seated.done = true;
        if (found.equals(seated.cued)) {
            return;
        }
        seated.cued = found;
        seated.cuedAt = now;
        if (serving.isEmpty()) {
            // action-bar: deepcharter.terminal.refusal.no_power
            player.sendOverlayMessage(TerminalRefusal.NO_POWER.message());
        } else {
            cue(player, pod, serving, closer);
        }
    }

    /** The terminals of {@code positions} that run now: a dead one is not named as one to use. */
    private static List<BlockPos> serving(ServerPlayer player, List<BlockPos> positions) {
        return positions.stream()
                .filter(pos -> player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal
                        && Terminals.canServe(player.level().getServer(), terminal.type(), pos))
                .toList();
    }

    /**
     * The terminals near the pod that the pilot can see but not reach: within {@link #NEAR_REACHES} reaches of the
     * hull, out of reach, and in sight. A terminal in reach but behind a wall is not one: driving closer would never
     * open it.
     */
    private static List<BlockPos> closer(ServerPlayer player, PodEntity pod) {
        double near = TerminalTuning.DEFAULT.maxDistance() * NEAR_REACHES;
        AABB box = pod.getBoundingBox();
        return SeatedTerminals.terminalsIn(player.level(), box.inflate(near)).stream()
                .filter(pos -> box.distanceToSqr(Vec3.atCenterOf(pos)) <= near * near)
                .filter(pos -> !Terminals.inReach(player, pos))
                .filter(pos -> SeatedTerminals.inSight(player, pos))
                .toList();
    }

    private static void cue(ServerPlayer player, PodEntity pod, List<BlockPos> inReach, List<BlockPos> closer) {
        Component reached = names(player, pod, inReach);
        player.sendOverlayMessage(
                closer.isEmpty()
                        ? Component.translatable("message.deepcharter.terminal.in_reach", reached)
                        : Component.translatable(
                                "message.deepcharter.terminal.in_reach.closer", reached, names(player, pod, closer)));
        if (TOLD.add(player.getUUID())) {
            player.sendSystemMessage(
                    Component.translatable("message.deepcharter.terminal.in_reach.how", Component.keybind("key.use")));
        }
        if (closer.isEmpty()) {
            TerminalEvents.IN_REACH.invoker().onInReach(player);
        }
    }

    /** The terminals at {@code positions}, by name, left to right as the pilot sees them. */
    private static Component names(ServerPlayer player, PodEntity pod, List<BlockPos> positions) {
        List<Component> names = positions.stream()
                .sorted(Comparator.<BlockPos>comparingDouble(pos -> leftToRight(pod, pos))
                        .thenComparing(Comparator.naturalOrder()))
                .map(pos -> name(player, pos))
                .toList();
        return ComponentUtils.formatList(names, Component.literal(", "));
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
        String key = "deepcharter.terminal.short." + type.id().getPath();
        return Language.getInstance().has(key)
                ? Component.translatable(key)
                : Component.translatableWithFallback(key, type.block().getName().getString());
    }
}
