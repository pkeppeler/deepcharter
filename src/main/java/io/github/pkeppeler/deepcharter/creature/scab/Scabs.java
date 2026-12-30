package io.github.pkeppeler.deepcharter.creature.scab;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What brings the Scabs (#931): the heat of a crewed pod's drill in the Magma Belt. It gathers while the drill works
 * and goes while it does not, so a crew that drills in turns with other work stays under it. A drill hot enough draws
 * a pair out of the nearest open lava, if it can walk from there to where the bore left the open ground, and the pair
 * closes the bore from there on. Five seconds of quiet send it home. Nothing here is saved. Server thread only.
 */
public final class Scabs {
    /**
     * @param ticks     ticks of drilling the rock holds the heat of; below 0 for what a pod has free
     * @param lastDrill the level's game time when the drill last worked
     * @param nextLook  the game time from which it may next be asked whether a pair can come
     */
    private record Heat(float ticks, long lastDrill, long nextLook) {}

    /**
     * The pair that a pod has drawn.
     *
     * @param cells every cell of the rows it closes, which grow as the bore goes on, and the leaks it stopped
     * @param scabs its bodies
     * @param shut  whether a row of its lid is shut, and the crew has been told
     * @param came  the level's game time at which it came out
     * @param until the level's game time at which it goes home if it has laid nothing more
     */
    private record Pair(
            ServerLevel level,
            FreshBores.Row mouth,
            Set<BlockPos> cells,
            List<Scab> scabs,
            boolean shut,
            long came,
            long until) {
        /** This pair, which has just laid a cell. */
        private Pair laid(long now) {
            return new Pair(
                    level,
                    mouth,
                    cells,
                    scabs,
                    shut,
                    came,
                    now + ScabTuning.DEFAULT.draw().stayTicks());
        }

        /** This pair, whose lid the crew knows of. */
        private Pair told() {
            return new Pair(level, mouth, cells, scabs, true, came, until);
        }
    }

    private static final Map<PodEntity, Heat> HEAT = new MapMaker().weakKeys().makeMap();
    private static final Map<PodEntity, Pair> PAIRS = new MapMaker().weakKeys().makeMap();

    /** Ticks for which a drill that works stands still between two rows, at most. */
    private static final int DRILL_PAUSE = 10;

    private Scabs() {}

    public static void init() {
        Scab.register();
        PodEvents.AFTER_TICK.register(Scabs::afterTick);
    }

    /** Whether a pair is at work over the crust at {@code pos}, which does not cool while it is. */
    static boolean keepHot(ServerLevel level, BlockPos pos) {
        return PAIRS.values().stream()
                .anyMatch(pair -> pair.level() == level
                        && pair.cells().contains(pos)
                        && pair.scabs().stream().anyMatch(scab -> scab.isAlive() && scab.arrived()));
    }

    /** Whether the crew of {@code pod} has the Scabs to deal with: a pair is out for it, or a lid is over it. */
    public static boolean trouble(PodEntity pod) {
        return outFor(pod) || ScabLid.over(pod).isPresent();
    }

    /** Whether a pair is out for {@code pod}. */
    public static boolean outFor(PodEntity pod) {
        return PAIRS.containsKey(pod);
    }

    /** Whether a pod is still there that {@code scab} came for. One that is gone has no tick to send them home in. */
    static boolean isSent(Scab scab) {
        PAIRS.keySet().removeIf(PodEntity::isRemoved);
        return PAIRS.values().stream().anyMatch(pair -> pair.scabs().contains(scab));
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        Pair pair = PAIRS.get(pod);
        boolean draws = draws(level, pod);
        if (pair == null && !draws) {
            HEAT.remove(pod);
            return;
        }
        ScabTuning.Draw tuning = ScabTuning.DEFAULT.draw();
        long now = level.getGameTime();
        Heat heat = heat(pod, tuning, draws && pod.drilling(), now);
        HEAT.put(pod, heat);
        if (pair != null) {
            boolean quiet = now - heat.lastDrill() > tuning.quietTicks();
            if (now - pair.came() == ScabTuning.REMIND_TICKS && now - heat.lastDrill() <= DRILL_PAUSE) {
                // Another line may have covered the first.
                ScabWords.stop(pod);
            }
            boolean lured = pair.level() == level && isLured(level, pod, pair.mouth());
            Optional<Pair> stays =
                    !draws || quiet || lured || pair.level() != level ? Optional.empty() : work(pair, pod, now);
            stays.ifPresent(still -> PAIRS.put(pod, still));
            if (stays.isEmpty()) {
                if (quiet) {
                    ScabWords.turnBack(pod);
                } else if (lured) {
                    ScabWords.lured(pod);
                }
                pair.scabs().forEach(Scab::goHome);
                PAIRS.remove(pod);
                HEAT.put(pod, new Heat(-tuning.restTicks(), heat.lastDrill(), 0));
            }
        } else if (pod.drilling() && heat.ticks() >= tuning.warmTicks() && now >= heat.nextLook() && mayCome(level)) {
            HEAT.put(pod, new Heat(heat.ticks(), heat.lastDrill(), now + tuning.checkTicks()));
            send(level, pod);
        }
    }

    private static Heat heat(PodEntity pod, ScabTuning.Draw tuning, boolean drills, long now) {
        Heat before = HEAT.getOrDefault(pod, new Heat(0, now, 0));
        if (drills) {
            float gain = 1 - tuning.radiatorPart() * (1 - PodComponents.radiatorRatio(pod));
            if (DrifterAlarm.isRinging(pod.level(), pod.getBlockY())) {
                gain *= tuning.alarmTimes();
            }
            return new Heat(Math.min(tuning.warmTicks(), before.ticks() + gain), now, before.nextLook());
        }
        // What is free stays free: only heat cools.
        float cooled = before.ticks() > 0 ? Math.max(0, before.ticks() - tuning.coolShare()) : before.ticks();
        return new Heat(cooled, before.lastDrill(), before.nextLook());
    }

    /**
     * Whether {@code pod}'s drill would draw them: a working pod in their layer with somebody at its controls who can
     * be harmed. So a creative player who drills draws none, whoever else is aboard.
     */
    private static boolean draws(ServerLevel level, PodEntity pod) {
        Player minding = PodSeats.onWatch(pod);
        return minding != null
                && !minding.isCreative()
                && !minding.isSpectator()
                && !Wrecks.isWreck(pod)
                && level.getNoiseBiome(pod.getBlockX() >> 2, pod.getBlockY() >> 2, pod.getBlockZ() >> 2)
                        .is(FreshBores.MAGMA_BELT);
    }

    /** A mob the mod places itself honours the game's off switches: the {@code spawn_mobs} rule, and Peaceful. */
    private static boolean mayCome(ServerLevel level) {
        return level.getGameRules().get(GameRules.SPAWN_MOBS) && level.getDifficulty() != Difficulty.PEACEFUL;
    }

    private static void send(ServerLevel level, PodEntity pod) {
        ScabTuning.Draw tuning = ScabTuning.DEFAULT.draw();
        PAIRS.keySet().removeIf(PodEntity::isRemoved);
        // Those on their way home count until they are gone, and those that left with their chunk do not.
        // entity-query: one on ground that is not loaded is gone, for it is never saved
        int out = level.getEntities(Scab.TYPE, Entity::isAlive).size();
        int come = Math.min(
                DrifterAlarm.isRinging(level, pod.getBlockY()) ? tuning.alarmPair() : tuning.pair(),
                tuning.most() - out);
        if (come < tuning.pair() || LiningStrain.needsTheCrew(pod)) {
            return;
        }
        List<FreshBores.Row> bored = FreshBores.of(level, pod.getUUID());
        Optional<FreshBores.Row> open = ScabWalk.mouth(level, bored, pod.position());
        if (open.isEmpty()) {
            return;
        }
        FreshBores.Row mouth = open.get();
        if (isLured(level, pod, mouth)) {
            return;
        }
        // They come for a row that they can close or a leak, so not yet while the pod is still under the mouth. Asked
        // before the search for a way, which costs far more.
        if (inward(bored, mouth, pod).stream().noneMatch(row -> isWork(level, pod, row))) {
            return;
        }
        Optional<ScabWalk.Found> found = ScabWalk.find(level, bored, mouth, clearOfCrews(level, pod.position()));
        if (found.isEmpty() || !level.isPositionEntityTicking(found.get().way().getFirst())) {
            return;
        }
        List<Scab> scabs = new ArrayList<>();
        for (int n = 0; n < come; n++) {
            Scab scab = Scab.TYPE.create(level, EntitySpawnReason.EVENT);
            if (scab == null) {
                throw new IllegalStateException(
                        "The Scab could not be created in " + level.dimension().identifier());
            }
            // Each a step behind the one before it, and so a step from it at the mouth.
            List<BlockPos> way = found.get().way();
            // From close by they set out later, so a crew always has as long to let go.
            int early = Math.max(0, tuning.minSteps() - way.size());
            scab.come(way.subList(0, way.size() - n), (int) Math.ceil(early / tuning.speed()));
            level.addFreshEntity(scab);
            scabs.add(scab);
        }
        long there =
                (long) Math.ceil(Math.max(tuning.minSteps(), found.get().way().size()) / tuning.speed());
        PAIRS.put(
                pod,
                new Pair(
                        level,
                        mouth,
                        new HashSet<>(),
                        scabs,
                        false,
                        level.getGameTime(),
                        level.getGameTime() + there + tuning.stayTicks()));
        ScabWords.come(pod);
    }

    private static boolean isWork(ServerLevel level, PodEntity pod, FreshBores.Row row) {
        return ScabCrust.leak(level, row).isPresent()
                || (ScabCrust.canClose(level, row)
                        && ScabCrust.wayHome(level, pod, row).isEmpty());
    }

    /** Whether a cell is far enough from every pod and every person on foot for a pair to come out there. */
    private static Predicate<BlockPos> clearOfCrews(ServerLevel level, Vec3 middle) {
        ScabTuning.Draw tuning = ScabTuning.DEFAULT.draw();
        AABB reach = AABB.ofSize(middle, 1, 1, 1).inflate(2 * tuning.maxSteps());
        // entity-query: whoever is on ground that is not loaded sees nothing come out of it
        List<AABB> near = level
                .getEntities(
                        (Entity) null,
                        reach,
                        one -> one instanceof PodEntity
                                || (one instanceof Player && !one.isPassenger() && !one.isSpectator()))
                .stream()
                .map(Entity::getBoundingBox)
                .toList();
        double least = tuning.outFrom() * tuning.outFrom();
        return cell -> near.stream().allMatch(box -> box.distanceToSqr(Vec3.atCenterOf(cell)) > least);
    }

    /** The rows that a pair closes: the mouth, and those next to it on the pod's side of it. */
    private static List<FreshBores.Row> inward(List<FreshBores.Row> bored, FreshBores.Row mouth, PodEntity pod) {
        double side = Math.signum(pod.position().get(mouth.axis()) - mouth.at());
        BlockPos corner = mouth.cells().getFirst();
        return bored.stream()
                .filter(row -> row.axis() == mouth.axis())
                .filter(row -> {
                    int in = row.at() - mouth.at();
                    return in * side >= 0
                            && Math.abs(in) < ScabTuning.DEFAULT.draw().rows()
                            && corner.relative(mouth.axis(), in)
                                    .equals(row.cells().getFirst());
                })
                .sorted(Comparator.comparingInt(row -> Math.abs(row.at() - mouth.at())))
                .toList();
    }

    /** Whether a flare burns by {@code pod} or by {@code mouth}: hotter than any drill, so they go to no bore there. */
    private static boolean isLured(ServerLevel level, PodEntity pod, FreshBores.Row mouth) {
        int reach = ScabTuning.DEFAULT.draw().flareReach();
        Vec3 middle = Vec3.atCenterOf(mouth.cells().get(mouth.cells().size() / 2));
        return DrawSources.flareBurns(level, pod.getBoundingBox().getCenter(), reach)
                || DrawSources.flareBurns(level, middle, reach);
    }

    /**
     * One tick of {@code pair}, and the pair as it goes on; empty when it has nothing left to do, nothing that waiting
     * would let it do, or has waited long enough.
     */
    private static Optional<Pair> work(Pair pair, PodEntity pod, long now) {
        ServerLevel level = pair.level();
        ScabTuning.Draw tuning = ScabTuning.DEFAULT.draw();
        List<Scab> alive = pair.scabs().stream().filter(Scab::isAlive).toList();
        if (alive.isEmpty() || now > pair.until() || ScabWalk.lined(new LoadedBlocks(level), pair.mouth())) {
            return Optional.empty();
        }
        long working = alive.stream().filter(Scab::arrived).count();
        if (working == 0 || now % Math.max(1, tuning.layTicks() / working) != 0) {
            return Optional.of(pair);
        }
        List<FreshBores.Row> rows = inward(FreshBores.of(level, pod.getUUID()), pair.mouth(), pod);
        rows.forEach(row -> pair.cells().addAll(row.cells()));
        // Lava that runs in they stop first, and a row has to drain before it can close.
        Optional<BlockPos> leak = rows.stream()
                .flatMap(row -> ScabCrust.leak(level, row).stream())
                .findFirst();
        if (leak.isPresent()) {
            ScabCrust.plug(level, leak.get());
            pair.cells().add(leak.get());
            return Optional.of(pair.laid(now));
        }
        boolean waits = rows.size() < tuning.rows() || rows.stream().anyMatch(row -> ScabCrust.runs(level, row));
        // The deepest first, so that it closes toward the mouth where they stand.
        for (FreshBores.Row row : rows.reversed()) {
            if (ScabCrust.wayHome(level, pod, row).isPresent()) {
                continue;
            }
            Optional<BlockPos> laid = ScabCrust.layNext(level, row);
            if (laid.isPresent()) {
                Pair on = pair.laid(now);
                if (row.cells().stream()
                        .allMatch(cell -> level.getBlockState(cell).is(ScabCrust.BLOCK))) {
                    SpacedSounds.play(level, laid.get(), DeepSound.CREATURE_SCAB_LAY, 1f, 1f, SpacedSounds.ONCE_A_TICK);
                    if (!on.shut()) {
                        ScabWords.shut(level, row, pod);
                        on = on.told();
                    }
                }
                return Optional.of(on);
            }
            waits |= ScabCrust.refusal(level, row)
                    .filter(ScabCrust.Refusal::passes)
                    .isPresent();
        }
        return waits ? Optional.of(pair) : Optional.empty();
    }
}
