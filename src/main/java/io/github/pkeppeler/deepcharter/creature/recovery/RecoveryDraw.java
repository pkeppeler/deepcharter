package io.github.pkeppeler.deepcharter.creature.recovery;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.creature.Tallies;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.transmission.ActThree;
import io.github.pkeppeler.deepcharter.transmission.TransmissionEvents;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.gamerules.GameRules;

/**
 * What brings a Recovery unit (#930): being below the authorised area with ore, in act 3. Every few seconds each
 * crewed pod and each person on foot there has a chance of one, by their zone; a Tally that has watched a pod by the
 * Conduit calls one. No zone above the area has a chance, so nothing comes there. After a visit its charter and its
 * people have a pause. Nothing of this is saved.
 */
public final class RecoveryDraw {
    /** Why none comes to a body that a unit could come to ({@link RecoveryUnits.Refusal} has the rest). */
    public enum Pause {
        /** The Chairman has not turned on their charter yet. */
        NOT_ACT_THREE,
        /** A visit is not long over, or act 3 has only just begun. */
        RESTS,
        /** Enough of them are in the level. */
        CROWDED,
        /** At an outpost. */
        OUTPOST,
        /** The tank would not last the climb home. */
        LOW_TANK,
        /** On foot with nobody near, and no way to a pod of their own. */
        ALONE
    }

    /** Until when a charter, and a person, has no other visit, in game time. */
    private static final Map<CharterId, Long> CHARTERS = new HashMap<>();

    private static final Map<UUID, Long> PEOPLE = new HashMap<>();
    /** The same for a person on foot who was visited on foot: a pod they get into is not spared by it. */
    private static final Map<UUID, Long> WALKERS = new HashMap<>();
    /** Until when no Tally comes to watch for a charter that has broken one. */
    private static final Map<CharterId, Long> UNWATCHED = new HashMap<>();
    /** Until when a call for each pod stands. */
    private static final Map<PodEntity, Long> CALLS = new MapMaker().weakKeys().makeMap();

    /** Those that it sent and that are still about. */
    private static final Set<RecoveryUnit> SENT =
            Collections.newSetFromMap(new MapMaker().weakKeys().makeMap());

    private static final Set<String> LOGGED_FAILURES = new HashSet<>();

    private RecoveryDraw() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(RecoveryDraw::tick);
        // Time to read the notice, and the rest of what a crew past it is told, before the first one comes.
        TransmissionEvents.FIRED.register((server, charter, transmission) -> {
            if (ActThree.beginsWith(transmission)) {
                long until = server.overworld().getGameTime()
                        + RecoveryTuning.DEFAULT.draw().gapTicks();
                CHARTERS.merge(charter, until, Math::max);
            }
        });
        ServerPlayerEvents.LEAVE.register(person -> {
            PEOPLE.remove(person.getUUID());
            WALKERS.remove(person.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            CHARTERS.clear();
            PEOPLE.clear();
            WALKERS.clear();
            UNWATCHED.clear();
            CALLS.clear();
            SENT.clear();
            LOGGED_FAILURES.clear();
        });
    }

    /**
     * Whether a level looks round in this tick: every few seconds, and never where the game has its mobs switched
     * off.
     */
    // test-seam: difficulty and rules are the whole server's, which other tests share
    public static boolean isTimeToLook(long now, Difficulty difficulty, boolean spawnsMobs) {
        return now % RecoveryTuning.DEFAULT.draw().checkTicks() == 0 && difficulty != Difficulty.PEACEFUL && spawnsMobs;
    }

    private static void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (!isTimeToLook(now, level.getDifficulty(), level.getGameRules().get(GameRules.SPAWN_MOBS))) {
            return;
        }
        List.of(CHARTERS.values(), PEOPLE.values(), WALKERS.values(), UNWATCHED.values())
                .forEach(pauses -> pauses.removeIf(until -> until <= now));
        SENT.removeIf(Entity::isRemoved);
        lookAtAll(
                level,
                level.players(),
                body -> Zones.of(level, body.getBlockY()).map(Zones.Zone::id),
                level.getRandom()::nextDouble,
                Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT));
    }

    /**
     * One look at everybody of {@code people}: a pod once, however many ride in it, and each person who rides in none.
     *
     * @param zoneOf where a body is; empty outside every zone
     * @param roll   a number from 0 to 1, asked anew for each chance
     * @param casing the Conduit's, by which a Tally may come to watch a pod
     */
    // test-seam: the tests say where each body is, and what is rolled
    public static void lookAtAll(
            ServerLevel level,
            List<ServerPlayer> people,
            Function<Entity, Optional<Identifier>> zoneOf,
            DoubleSupplier roll,
            Optional<BlockPos> casing) {
        Set<Entity> bodies = new LinkedHashSet<>();
        for (ServerPlayer person : people) {
            bodies.add(person.getVehicle() instanceof PodEntity pod ? pod : person);
        }
        for (Entity body : bodies) {
            Identifier zone = zoneOf.apply(body).orElse(null);
            if (zone == null || RecoveryTuning.DEFAULT.draw().chance(zone) <= 0) {
                continue;
            }
            try {
                look(level, body, zone, roll.getAsDouble());
                if (body instanceof PodEntity pod
                        && casing.filter(at -> Tallies.nearCasing(pod, at)).isPresent()) {
                    spot(level, pod, casing.get(), roll.getAsDouble());
                }
            } catch (RuntimeException e) {
                if (LOGGED_FAILURES.add(zone + " " + e.getClass().getName())) {
                    DeepCharter.LOGGER.error("Sending a Recovery unit failed in {}; more may fail", zone, e);
                }
            }
        }
    }

    /**
     * One look at {@code body} in {@code zone}: sends a unit where {@code roll}, 0 to 1, is under the zone's chance.
     */
    // test-seam: the tests name the zone, and read which unit came
    public static Optional<RecoveryUnit> look(ServerLevel level, Entity body, Identifier zone, double roll) {
        double chance = RecoveryTuning.DEFAULT.draw().chance(zone);
        if (chance <= 0 || (roll >= chance && !isCalledFor(level, body))) {
            return Optional.empty();
        }
        Optional<RecoveryMark> mark = markOf(body);
        if (mark.isEmpty()
                || RecoveryUnits.refusal(level, mark.get()).isPresent()
                || pauseOf(level, mark.get()).isPresent()) {
            return Optional.empty();
        }
        Optional<RecoveryUnit> sent = RecoveryUnits.send(level, mark.get());
        if (sent.isPresent()) {
            CALLS.remove(body);
            SENT.add(sent.get());
            // Again as it goes ({@link #pause}): this holds for one whose chunk unloads.
            pause(level, mark.get(), mark.get().charter());
        }
        return sent;
    }

    private static Optional<RecoveryMark> markOf(Entity body) {
        return switch (body) {
            case PodEntity pod -> Optional.of(new PodMark(pod));
            case ServerPlayer person -> Optional.of(new PersonMark(person));
            default -> Optional.empty();
        };
    }

    private static boolean isCalledFor(ServerLevel level, Entity body) {
        return body instanceof PodEntity pod && CALLS.getOrDefault(pod, 0L) > level.getGameTime();
    }

    /** A visit to {@code mark} is over, or has begun: no other for a while. */
    static void pause(ServerLevel level, RecoveryMark mark, Optional<CharterId> charter) {
        RecoveryTuning.Draw tuning = RecoveryTuning.DEFAULT.draw();
        long now = level.getGameTime();
        charter.ifPresent(visited -> CHARTERS.merge(visited, now + tuning.gapTicks(), Math::max));
        mark.people().forEach(person -> PEOPLE.merge(person.getUUID(), now + tuning.gapTicks(), Math::max));
        if (mark.body() instanceof ServerPlayer walker && !walker.isRemoved()) {
            WALKERS.merge(walker.getUUID(), now + tuning.footGapTicks(), Math::max);
        }
    }

    /** Why none comes to {@code body} now though it draws one; empty for one that has nothing of the kind. */
    // test-seam: the tests read why none comes
    public static Optional<Pause> pauseOf(ServerLevel level, Entity body) {
        return markOf(body).flatMap(mark -> pauseOf(level, mark));
    }

    private static Optional<Pause> pauseOf(ServerLevel level, RecoveryMark mark) {
        long now = level.getGameTime();
        Optional<CharterId> charter = mark.charter();
        if (charter.filter(id -> ActThree.entered(level.getServer(), id)).isEmpty()) {
            return Optional.of(Pause.NOT_ACT_THREE);
        }
        if (CHARTERS.getOrDefault(charter.get(), 0L) > now
                || mark.people().stream().anyMatch(person -> PEOPLE.getOrDefault(person.getUUID(), 0L) > now)
                || (mark.body() instanceof ServerPlayer walker && WALKERS.getOrDefault(walker.getUUID(), 0L) > now)) {
            return Optional.of(Pause.RESTS);
        }
        if (SENT.stream()
                        .filter(unit -> unit.isAlive() && unit.level() == level)
                        .count()
                >= RecoveryTuning.DEFAULT.draw().mostInLevel()) {
            return Optional.of(Pause.CROWDED);
        }
        OutpostData outposts = OutpostData.get(level.getServer());
        if (!outposts.isReadable()
                || outposts.containing(level.dimension(), mark.body().blockPosition())
                        .isPresent()) {
            return Optional.of(Pause.OUTPOST);
        }
        if (mark.body() instanceof PodEntity pod && !lastsHome(level, pod)) {
            return Optional.of(Pause.LOW_TANK);
        }
        return mark.body() instanceof ServerPlayer person && !hasHelp(level, person, charter.get())
                ? Optional.of(Pause.ALONE)
                : Optional.empty();
    }

    /**
     * Whether the tank of {@code pod} lasts the climb to sea level. One that is too heavy to climb at all is not short
     * of fuel: it has to lose weight first, and a full hold is not to keep a unit away.
     */
    private static boolean lastsHome(ServerLevel level, PodEntity pod) {
        OptionalDouble needs = ReturnGauge.litresToClimb(pod, Math.max(0, Depth.of(level, pod.getBlockY())));
        double has = pod.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(pod).tankLitres();
        return needs.isEmpty() || has >= needs.getAsDouble();
    }

    /** Whether a crewmate is near {@code person}, or an open way leads to a pod of their own. */
    private static boolean hasHelp(ServerLevel level, ServerPlayer person, CharterId charter) {
        RecoveryTuning.Draw tuning = RecoveryTuning.DEFAULT.draw();
        boolean company = level.players().stream()
                .filter(other -> other != person && other.isAlive() && !other.isSpectator())
                .filter(other -> other.distanceTo(person) <= tuning.helpBlocks())
                .anyMatch(other -> Charters.readableCharterOf(level.getServer(), other.getUUID())
                        .map(Charter::id)
                        .filter(charter::equals)
                        .isPresent());
        // entity-query: round a person, so in loaded chunks; a pod missed only keeps a unit away
        return company
                || level
                        .getEntitiesOfClass(
                                PodEntity.class,
                                person.getBoundingBox().inflate(tuning.podBlocks()),
                                pod -> !Wrecks.isWreck(pod)
                                        && PodComponents.ownerCharter(pod)
                                                .map(Charter::id)
                                                .filter(charter::equals)
                                                .isPresent())
                        .stream()
                        .anyMatch(pod -> RecoveryWay.between(level, person, pod.blockPosition())
                                .isPresent());
    }

    /** One look whether a Tally comes to watch {@code pod}, by the Conduit: only where a call could be answered. */
    private static void spot(ServerLevel level, PodEntity pod, BlockPos casing, double roll) {
        if (roll < RecoveryTuning.DEFAULT.draw().spotChance()
                && !isCalledFor(level, pod)
                && isWorthACall(level, pod)
                && new PodMark(pod)
                        .charter()
                        .filter(charter -> UNWATCHED.getOrDefault(charter, 0L) > level.getGameTime())
                        .isEmpty()) {
            // light-stops: the level's tick is the only way here, and it hands nothing back to a caller
            Tallies.sendSpotter(level, pod, casing);
        }
    }

    /** Whether a unit could come to {@code pod} now, so that a call for one would not lapse. */
    public static boolean isWorthACall(ServerLevel level, PodEntity pod) {
        RecoveryMark mark = new PodMark(pod);
        return RecoveryUnits.refusal(level, mark).isEmpty()
                && pauseOf(level, mark).isEmpty();
    }

    /** The crew of {@code pod} has broken the Tally that watched it: no other comes to watch for a while. */
    public static void broken(ServerLevel level, PodEntity pod) {
        long until = level.getGameTime() + RecoveryTuning.DEFAULT.draw().gapTicks();
        new PodMark(pod).charter().ifPresent(charter -> UNWATCHED.merge(charter, until, Math::max));
    }

    /** A Tally has called: a unit sets out for {@code pod} as soon as it can. */
    public static void call(ServerLevel level, PodEntity pod) {
        CALLS.put(pod, level.getGameTime() + RecoveryTuning.DEFAULT.draw().callTicks());
    }
}
