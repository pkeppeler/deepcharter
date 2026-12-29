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
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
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
        /** A visit is not long over. */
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
    /** Until when a call for each pod stands. */
    private static final Map<PodEntity, Long> CALLS = new MapMaker().weakKeys().makeMap();

    /** Those that it sent and that are still about. */
    private static final Set<RecoveryUnit> SENT = Collections.newSetFromMap(new WeakHashMap<>());

    private static final Set<String> LOGGED_FAILURES = new HashSet<>();

    private RecoveryDraw() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(RecoveryDraw::tick);
        ServerPlayerEvents.LEAVE.register(person -> PEOPLE.remove(person.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            CHARTERS.clear();
            PEOPLE.clear();
            CALLS.clear();
            SENT.clear();
            LOGGED_FAILURES.clear();
        });
    }

    private static void tick(ServerLevel level) {
        RecoveryTuning.Draw tuning = RecoveryTuning.DEFAULT.draw();
        long now = level.getGameTime();
        if (now % tuning.checkTicks() != 0
                || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().get(GameRules.SPAWN_MOBS)) {
            return;
        }
        CHARTERS.values().removeIf(until -> until <= now);
        PEOPLE.values().removeIf(until -> until <= now);
        SENT.removeIf(Entity::isRemoved);
        // Each pod once, however many ride in it.
        Set<Entity> bodies = new LinkedHashSet<>();
        for (ServerPlayer person : level.players()) {
            bodies.add(person.getVehicle() instanceof PodEntity pod ? pod : person);
        }
        for (Entity body : bodies) {
            Zones.of(level, body.getBlockY()).ifPresent(zone -> {
                try {
                    look(level, body, zone.id(), level.getRandom().nextDouble());
                    if (body instanceof PodEntity pod) {
                        spot(level, pod, zone.id(), level.getRandom().nextDouble());
                    }
                } catch (RuntimeException e) {
                    if (LOGGED_FAILURES.add(zone.id() + " " + e.getClass().getName())) {
                        DeepCharter.LOGGER.error("Sending a Recovery unit failed in {}; more may fail", zone.id(), e);
                    }
                }
            });
        }
    }

    /**
     * One look at {@code body} in {@code zone}: sends a unit where {@code roll}, 0 to 1, is under the zone's chance.
     */
    // test-seam: the tests name the zone, as none that has a chance is built yet, and read which unit came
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
        int gap = mark.body() instanceof ServerPlayer ? tuning.footGapTicks() : tuning.gapTicks();
        mark.people().forEach(person -> PEOPLE.merge(person.getUUID(), now + gap, Math::max));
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
                || mark.people().stream().anyMatch(person -> PEOPLE.getOrDefault(person.getUUID(), 0L) > now)) {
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

    /** Whether the tank of {@code pod} lasts the climb to sea level. */
    private static boolean lastsHome(ServerLevel level, PodEntity pod) {
        OptionalDouble needs = ReturnGauge.litresToClimb(pod, Math.max(0, Depth.of(level, pod.getBlockY())));
        double has = pod.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(pod).tankLitres();
        return needs.isPresent() && has >= needs.getAsDouble();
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

    /** One look whether a Tally comes to watch {@code pod} in {@code zone}: by the Conduit, where a unit could come. */
    private static void spot(ServerLevel level, PodEntity pod, Identifier zone, double roll) {
        RecoveryTuning.Draw tuning = RecoveryTuning.DEFAULT.draw();
        if (tuning.chance(zone) <= 0 || roll >= tuning.spotChance() || isCalledFor(level, pod)) {
            return;
        }
        Optional<BlockPos> casing = Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT);
        RecoveryMark mark = new PodMark(pod);
        if (casing.filter(at -> Tallies.nearCasing(pod, at)).isPresent()
                && RecoveryUnits.refusal(level, mark).isEmpty()
                && pauseOf(level, mark).isEmpty()) {
            // light-stops: the level's tick is the only way here, and it hands nothing back to a caller
            Tallies.sendSpotter(level, pod, casing.get());
        }
    }

    /** Whether a Tally that watches {@code pod} still sees somebody to call for. */
    public static boolean isWorthACall(ServerLevel level, PodEntity pod) {
        return RecoveryUnits.refusal(level, new PodMark(pod)).isEmpty();
    }

    /** A Tally has called: a unit sets out for {@code pod} as soon as it can. */
    public static void call(ServerLevel level, PodEntity pod) {
        CALLS.put(pod, level.getGameTime() + RecoveryTuning.DEFAULT.draw().callTicks());
    }
}
