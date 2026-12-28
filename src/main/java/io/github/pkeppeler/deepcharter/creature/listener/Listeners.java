package io.github.pkeppeler.deepcharter.creature.listener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Lattice's Listeners (#928): puts them where they stand while somebody is near, wakes them to what rings
 * ({@link Rings}), and says to whoever rang what woke them. Nothing is saved: {@link ListenerStands} says from the
 * world's seed where each one stands.
 */
public final class Listeners {
    static final Identifier FIRST_MARK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_listener");

    /** Ticks between two looks at what rings: a look asks for a way to it, which is what costs. */
    private static final int LOOK_TICKS = 20;

    private static final int SECOND_TICKS = 20;
    /** How near a person is told of a ring that nobody made, or of one that wakes; and two rings are one place. */
    private static final double TOLD_BLOCKS = 48;

    /** What is known of a level's cells. Server thread only. */
    private static final class Cells {
        /** The place in each cell near somebody, once it has been looked for. */
        final Map<Long, Optional<BlockPos>> places = new HashMap<>();

        final Map<Long, Listener> standing = new HashMap<>();
        /** The game time until which a cell stays empty. */
        final Map<Long, Long> emptyUntil = new HashMap<>();
        /** The rings that woke one a moment ago: each wakes the next only after a while. */
        final List<Waking> wakings = new ArrayList<>();
    }

    /** A ring at {@code at} woke one at game time {@code when}. */
    private record Waking(Vec3 at, long when) {}

    private static final Map<ResourceKey<Level>, Cells> LEVELS = new HashMap<>();

    /** Where they stay as they are, whatever rings. Filled at init and never cleared. */
    private static final List<BiPredicate<ServerLevel, Vec3>> KEPT = new ArrayList<>();

    /** What does not wake one that stands somewhere. */
    @FunctionalInterface
    public interface Deaf {
        boolean isTo(ServerLevel level, Vec3 at, Rings.Ring ring);
    }

    /** Filled at init and never cleared. */
    private static final List<Deaf> DEAF = new ArrayList<>();

    private Listeners() {}

    /** One that stands where {@code deaf} holds for a ring does not wake to that ring. */
    public static void deafTo(Deaf deaf) {
        DEAF.add(deaf);
    }

    /** None wakes where {@code keeps} holds: a greater danger is awake there. */
    public static void keepAsleep(BiPredicate<ServerLevel, Vec3> keeps) {
        KEPT.add(keeps);
    }

    public static void init() {
        Rings.init();
        Echoes.init();
        PodSonarBurst.BURST.register(burst -> stun(
                burst.level(),
                burst.origin(),
                SonarBurstTuning.DEFAULT.stunBlocks(),
                SonarBurstTuning.DEFAULT.stunTicks()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LEVELS.clear());
        ServerTickEvents.END_LEVEL_TICK.register(Listeners::tick);
        PodEvents.AFTER_TICK.register(pod -> {
            if (pod.tickCount % SECOND_TICKS == 0) {
                Rings.forgetGrace(pod);
            }
        });
        BreachEvents.CROSSED.register((entity, from, to, fromLayer, toLayer) -> {
            if (toLayer == DrifterAlarm.LATTICE && fromLayer < toLayer && entity instanceof ServerPlayer) {
                landed(to, entity.position());
            }
        });
    }

    private static Cells cells(ServerLevel level) {
        return LEVELS.computeIfAbsent(level.dimension(), key -> new Cells());
    }

    /** A crew has come down at {@code at}: whatever stood within reach of it, out of everyone's sight, does not. */
    private static void landed(ServerLevel level, Vec3 at) {
        ListenerLandings.add(level, at);
        Cells cells = cells(level);
        double near = ListenerTuning.DEFAULT.stands().landingBlocks();
        for (Listener listener : List.copyOf(cells.standing.values())) {
            if (listener.phase() == Listener.Phase.STAND
                    && listener.position().closerThan(at, near)
                    && !ListenerStands.inSight(level, listener.blockPosition())) {
                listener.discard();
            }
        }
    }

    private static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % LOOK_TICKS != 0) {
            return;
        }
        Cells cells = LEVELS.get(level.dimension());
        if (now % ListenerTuning.DEFAULT.stands().sweepTicks() == 0) {
            List<ServerPlayer> down = level.players().stream()
                    .filter(player -> !player.isSpectator() && DrifterAlarm.inLattice(level, player.getBlockY()))
                    .toList();
            if (!down.isEmpty() && mayPlace(level)) {
                cells = cells(level);
                fill(level, cells, down);
            }
            if (cells != null) {
                forget(level, cells);
            }
        }
        if (cells != null && !cells.standing.isEmpty()) {
            listen(level, cells);
        }
    }

    /** A mob the mod places itself honours the game's off switches: the {@code spawn_mobs} rule, and Peaceful. */
    private static boolean mayPlace(ServerLevel level) {
        return level.getGameRules().get(GameRules.SPAWN_MOBS) && level.getDifficulty() != Difficulty.PEACEFUL;
    }

    /** Takes away those that nobody is near any more, and what is known of their cells. */
    private static void forget(ServerLevel level, Cells cells) {
        double far = ListenerTuning.DEFAULT.stands().forgetBlocks();
        cells.standing.values().removeIf(listener -> {
            if (!listener.isRemoved() && !near(level, listener.position(), far)) {
                listener.discard();
            }
            return listener.isRemoved();
        });
        cells.places.keySet().removeIf(cell -> !near(level, ListenerStands.middle(cell), far));
        cells.emptyUntil.values().removeIf(until -> until <= level.getGameTime());
    }

    private static boolean near(ServerLevel level, Vec3 at, double blocks) {
        return level.players().stream()
                .anyMatch(player -> !player.isSpectator() && player.position().closerThan(at, blocks));
    }

    /** Puts one in each cell near {@code people} that has a place for it, has none, and is not to stay empty. */
    private static void fill(ServerLevel level, Cells cells, List<ServerPlayer> people) {
        ListenerTuning.Stands tuning = ListenerTuning.DEFAULT.stands();
        int side = tuning.cellBlocks();
        int reach = Mth.ceil(tuning.nearBlocks() / side);
        Set<Long> near = new TreeSet<>();
        for (ServerPlayer person : people) {
            BlockPos at = person.blockPosition();
            for (BlockPos step : BlockPos.betweenClosed(-reach, -reach, -reach, reach, reach, reach)) {
                long cell = ListenerStands.cell(at.offset(step.multiply(side)));
                Vec3 middle = ListenerStands.middle(cell);
                if (DrifterAlarm.inLattice(level, Mth.floor(middle.y))
                        && middle.closerThan(person.position(), tuning.nearBlocks())) {
                    near.add(cell);
                }
            }
        }
        int looked = 0;
        for (long cell : near) {
            Optional<BlockPos> place = cells.places.get(cell);
            // Most cells have no place, and those are asked nothing more.
            if ((place != null && place.isEmpty())
                    || cells.standing.containsKey(cell)
                    || cells.emptyUntil.containsKey(cell)
                    || !ListenerStands.isLoaded(level, cell)) {
                continue;
            }
            if (place == null) {
                if (looked >= tuning.cellsASweep()) {
                    continue;
                }
                looked++;
                place = ListenerStands.find(level, cell);
                cells.places.put(cell, place);
            }
            place.filter(at -> mayStand(level, at)).ifPresent(at -> put(level, cells, cell, at));
        }
    }

    /** Whether one may appear at {@code at} now, which a crew may have changed since the place was found. */
    // test-seam: a test breaks each rule by itself, at a place it built, where the seed would have to be lucky
    public static boolean mayStand(ServerLevel level, BlockPos at) {
        ListenerTuning.Stands tuning = ListenerTuning.DEFAULT.stands();
        Vec3 middle = Vec3.atBottomCenterOf(at);
        int zone = LayerChain.layerAt(level, at.getY())
                .map(band -> Zones.index(band, at.getY()))
                .orElse(0);
        return level.isPositionEntityTicking(at)
                && !ListenerLandings.isNear(level, middle, tuning.landingBlocks())
                && cells(level).standing.values().stream()
                                .filter(other ->
                                        !other.isRemoved() && other.position().closerThan(middle, tuning.mostBlocks()))
                                .count()
                        < tuning.most().get(Math.min(zone, tuning.most().size() - 1))
                && ListenerStands.fits(level, new LoadedBlocks(level), at)
                && !ListenerStands.inSight(level, at);
    }

    private static void put(ServerLevel level, Cells cells, long cell, BlockPos at) {
        // Turned by its place, so that it stands the same way when a crew comes back.
        float facing = Math.floorMod(at.hashCode(), 8) * 45f;
        cells.standing.put(cell, place(level, Vec3.atBottomCenterOf(at), facing));
    }

    /** One that stands at {@code at}. */
    private static Listener place(ServerLevel level, Vec3 at, float facing) {
        Listener listener = CreatureRegistry.LISTENER.create(level, EntitySpawnReason.EVENT);
        if (listener == null) {
            throw new IllegalStateException(
                    "The Listener could not be created in " + level.dimension().identifier());
        }
        listener.standAt(at, facing);
        level.addFreshEntity(listener);
        return listener;
    }

    /** One that stands at {@code at}, as if its cell had it there. */
    // test-seam: a test stages one in a room of its own, where the seed puts none
    public static Listener stage(ServerLevel level, Vec3 at) {
        Listener listener = place(level, at, 0f);
        // A key of its own, of no cell, so that a room holds as many as a test puts there.
        cells(level).standing.put(Long.MIN_VALUE + listener.getId(), listener);
        return listener;
    }

    /** Makes the rolls for false contacts in {@code pod}'s pings come from {@code random}. */
    // test-seam: a test of an Echo seeds its pod: one ping in four has one
    public static void seedEchoes(PodEntity pod, RandomSource random) {
        Echoes.seed(pod, random);
    }

    /** {@code listener} broke or fell to dust: its cell stays empty for a while. */
    static void gone(ServerLevel level, Listener listener) {
        Cells cells = cells(level);
        long until = level.getGameTime() + ListenerTuning.DEFAULT.stands().emptyTicks();
        cells.standing.entrySet().removeIf(entry -> {
            if (entry.getValue() != listener) {
                return false;
            }
            cells.emptyUntil.put(entry.getKey(), until);
            return true;
        });
    }

    /** How many times as far as usual they hear at {@code y}: farther while the zone's alarm rings. */
    static double hearing(ServerLevel level, int y) {
        return DrifterAlarm.isRinging(level, y) ? ListenerTuning.DEFAULT.body().alarmHearing() : 1;
    }

    /** Wakes, of those that stand, the nearest to each ring that has a way to it, one at a time round one place. */
    private static void listen(ServerLevel level, Cells cells) {
        if (!Rings.isAnything(level)) {
            return;
        }
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        long now = level.getGameTime();
        cells.wakings.removeIf(waking -> now - waking.when() >= tuning.wakeEvery());
        List<Woken> near = new ArrayList<>();
        for (Listener listener : cells.standing.values()) {
            if (listener.sleeps()
                    && !listener.isRemoved()
                    && KEPT.stream().noneMatch(keeps -> keeps.test(level, listener.position()))) {
                Rings.heard(
                                level,
                                listener.position(),
                                hearing(level, listener.getBlockY()),
                                ring -> DEAF.stream().noneMatch(deaf -> deaf.isTo(level, listener.position(), ring)))
                        .ifPresent(ring -> near.add(new Woken(listener, ring)));
            }
        }
        near.sort(Comparator.comparingDouble(
                woken -> woken.listener().position().distanceToSqr(woken.ring().at())));
        for (Woken woken : near) {
            Vec3 at = woken.ring().at();
            if (cells.wakings.stream().noneMatch(waking -> waking.at().closerThan(at, TOLD_BLOCKS))
                    && room(level, cells, at)
                    && woken.listener().reaches(at)) {
                cells.wakings.add(new Waking(at, now));
                woken.listener().wake(woken.ring());
                tell(level, woken);
            }
        }
    }

    private record Woken(Listener listener, Rings.Ring ring) {}

    /**
     * Whether one more may be awake near {@code at}: so many for each crewed pod there, and for people alone. Near is
     * as far as anything is heard, so that one still on its way from there counts.
     */
    private static boolean room(ServerLevel level, Cells cells, Vec3 at) {
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        double near = ListenerTuning.DEFAULT.ringing().most();
        long awake = cells.standing.values().stream()
                .filter(listener -> listener.isAwake()
                        && !listener.isRemoved()
                        && listener.position().closerThan(at, near))
                .count();
        // entity-query: round a ring that a ticking pod or a person made; one it misses only lowers the limit
        int pods = level.getEntitiesOfClass(
                        PodEntity.class, AABB.ofSize(at, 2 * near, 2 * near, 2 * near), Listener::isCrewed)
                .size();
        int each = tuning.awake() + (DrifterAlarm.isRinging(level, Mth.floor(at.y)) ? tuning.awakeAlarm() : 0);
        return awake < (long) each * Math.max(1, pods);
    }

    /**
     * Says what woke it and how to be rid of it to whoever rang, or, where nobody did, to everybody near. A person on
     * foot whom it may come upon is told what they are, the first time, whoever rang.
     */
    private static void tell(ServerLevel level, Woken woken) {
        Rings.Ring ring = woken.ring();
        Component line = Component.translatable(ring.cause().line());
        for (ServerPlayer player : level.players()) {
            boolean beside = OnFoot.is(player)
                    && player.position().closerThan(woken.listener().position(), TOLD_BLOCKS);
            boolean rang = isFor(ring, player);
            if (rang || beside) {
                if (explain(player)) {
                    // Together, in the chat: its lines would lie over the action bar.
                    player.sendSystemMessage(line);
                    continue;
                }
                if (!rang) {
                    continue;
                }
                // action-bar: creature.deepcharter.listener_woke_drill creature.deepcharter.listener_woke_ping
                // action-bar: creature.deepcharter.listener_woke_blast creature.deepcharter.listener_woke_hand
                // action-bar: creature.deepcharter.listener_woke_decoy creature.deepcharter.listener_woke_machine
                player.sendOverlayMessage(line);
            }
        }
    }

    /** One that woke to {@code ring} gives up: whoever was told of it is told that it is over. */
    static void tellGone(ServerLevel level, Rings.Ring ring) {
        level.players().stream()
                .filter(player -> isFor(ring, player))
                .forEach(player ->
                        player.sendOverlayMessage(Component.translatable("creature.deepcharter.listener_leaves")));
    }

    private static boolean isFor(Rings.Ring ring, ServerPlayer player) {
        return ring.maker() == null
                ? player.position().closerThan(ring.at(), TOLD_BLOCKS)
                : ring.maker().equals(player.getUUID())
                        || (player.getVehicle() instanceof PodEntity pod
                                && ring.maker().equals(pod.getUUID()));
    }

    /** Tells {@code player} once ever what they are and how to be rid of one; false when they were told before. */
    private static boolean explain(ServerPlayer player) {
        if (ReadMarks.isReadable(player) && !ReadMarks.isRead(player, FIRST_MARK)) {
            ReadMarks.mark(player, FIRST_MARK);
            player.sendSystemMessage(Component.translatable("creature.deepcharter.listener_first"));
            return true;
        }
        return false;
    }

    /** A sonar burst at {@code at}: each within {@code blocks} does nothing for {@code ticks}. How many it held. */
    public static int stun(ServerLevel level, Vec3 at, double blocks, int ticks) {
        @Nullable Cells cells = LEVELS.get(level.dimension());
        int stunned = 0;
        if (cells != null) {
            for (Listener listener : cells.standing.values()) {
                if (!listener.isRemoved() && listener.position().closerThan(at, blocks) && listener.stun(ticks)) {
                    stunned++;
                }
            }
        }
        return stunned;
    }
}
