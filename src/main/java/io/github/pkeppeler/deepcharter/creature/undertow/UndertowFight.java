package io.github.pkeppeler.deepcharter.creature.undertow;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Signs;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.SignalDecay;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

/**
 * The Undertow awake in one lair (#922). It breathes the water in and out: it circles the crew, lies still and draws
 * their pods toward its mouth, coils round one that reaches it, and, hurt by a charge, throws the water off. Two rules
 * answer all of it: rock between a pod and its mouth keeps the water off, and a drill that bites rock holds the pod.
 *
 * <p>How far each charter has driven it down is the world's ({@link UndertowData}); where it is and what it is doing is
 * in memory, and a lair that is loaded again starts with the warning.
 */
final class UndertowFight {
    private static final int TICKS_PER_SECOND = 20;
    /** Ticks between two looks at where the water goes, for the signs that clients see. */
    private static final int FLOW_TICKS = 5;
    /** Ticks a draw goes on with nothing in it to carry. */
    private static final int IDLE_DRAW_TICKS = 60;
    /** Ticks it lies on a decoy before the decoy is silent. */
    private static final int LURE_TICKS = 160;
    /** Ticks between two lines that say why it only circles: rock hides every pod. The first comes after a sixth. */
    private static final int UNSEEN_TICKS = 600;

    /** Ticks between two looks for open water to a pod, once it has circled long enough. */
    private static final int LOOK_TICKS = 10;
    /** Blocks from the floor to its middle line where it lies. */
    private static final double OVER_FLOOR = 2.5;
    /** Blocks it looks for the floor under it. */
    private static final int DEEPEST_FALL = 48;
    /** What a decoy's place is asked for with, when none sounds. */
    private static final Vec3 NOWHERE = new Vec3(0, Double.NEGATIVE_INFINITY, 0);
    /** Blocks it lifts a pod it takes, off the ground: a crewmate alone at the launcher is back at the controls. */
    private static final double LIFT = 0.25;
    /** The mark of the chat line that says, the first time a player meets it, what it is and what to do. */
    static final Identifier FIRST_MARK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_undertow");

    /** A share this near the whole counts as the whole: it is a sum of shares. */
    private static final float WHOLE = 0.999f;

    /** What it is doing. */
    enum Phase {
        STIRS,
        CIRCLES,
        DRAWS,
        COILS,
        /** It lies round a decoy. */
        LURED,
        THRASHES,
        SINKS
    }

    /**
     * A pod in its coils.
     *
     * @param at    where it is held
     * @param coils the coils left
     * @param cut   ticks of drilling at this one
     * @param ticks ticks held
     * @param numb  ticks since it last felt anything in the pod
     * @param pried whether the operator's arm has hold of this coil: the next tick takes it off
     */
    private record Held(UUID pod, Vec3 at, int coils, int cut, int ticks, int numb, boolean pried) {}

    /** What the fossil sensor names it by. */
    static final Identifier KIND = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow");

    /** Its own while this fight lasts, so that the listener follows one contact. */
    private final UUID id = UUID.randomUUID();

    private final BlockPos lair;
    private final UndertowBody body;
    private Phase phase = Phase.STIRS;
    /** Ticks since this phase began. */
    private int since;

    private int empty;
    /** Ticks since its draw last carried anything. */
    private int idle;
    /** Where the water goes to, or comes from. */
    private Vec3 mouth = Vec3.ZERO;

    /** Ticks it has circled and drawn in vain, a draw that carried no pod too: at {@code vainTicks} it may turn. */
    private int vain;
    /** As {@link #vain}, but over the whole turn: a turn refused does not set it back. */
    private int turn;
    /** Whether it has lain down in this turn to draw the pod that it hunts. */
    private boolean drew;
    /** The pod it swims round. */
    private @Nullable UUID hunted;
    /** The pods it has passed over, the longest ago first. */
    private final SequencedSet<UUID> passed = new LinkedHashSet<>();

    private @Nullable Held held;
    /** The pods that were told it is awake round them. */
    private Set<Entity> near = Set.of();

    private @Nullable Vec3 lure;
    /** Blocks each pod has been thrown in this throw, until it strikes rock. */
    private final Map<UUID, Double> thrown = new HashMap<>();

    private final Set<UUID> struckRock = new HashSet<>();
    /** How far down people of no charter have driven it, for as long as this fight lasts: it is kept nowhere. */
    private float strangers;

    /** Those who carry a sign of this fight. */
    private Set<Entity> signed = Set.of();

    UndertowFight(ServerLevel level, BlockPos lair, Zones.Span waters) {
        this.lair = lair;
        this.body = new UndertowBody(
                Vec3.atCenterOf(lair), level.getRandom().nextDouble() * 2 * Math.PI, waters.low(), waters.high());
    }

    BlockPos lair() {
        return lair;
    }

    /** Whether it has been driven down, and is still on its way. */
    boolean isSinking() {
        return phase == Phase.SINKS;
    }

    UndertowBody body() {
        return body;
    }

    /** Where it draws from while it lies still. */
    Optional<Vec3> mouth() {
        return switch (phase) {
            case DRAWS -> Optional.of(mouth);
            case COILS, LURED -> Optional.of(body.centre());
            case STIRS, CIRCLES, THRASHES, SINKS -> Optional.empty();
        };
    }

    /** What a pod's listener hears of it: its head, while it swims. Once it lies still there is nothing to hear. */
    Optional<PodListening.Voice> voice() {
        return phase == Phase.CIRCLES
                ? Optional.of(new PodListening.Voice(id, KIND, body.points().getFirst()))
                : Optional.empty();
    }

    /** The first row of water under its mouth while it draws, or its mouth in any other hold; empty while it swims. */
    Optional<Vec3> floorUnderMouth() {
        return mouth().map(at -> phase == Phase.DRAWS ? at.subtract(0, OVER_FLOOR, 0) : at);
    }

    /** Whether {@code at} is in its waters: in the Basin, and near enough to where it was woken. */
    boolean covers(ServerLevel level, Vec3 at) {
        double reach = UndertowTuning.DEFAULT.lairBlocks();
        return Undertow.inBasin(level, Mth.floor(at.y))
                && Mth.square(at.x - lair.getX()) + Mth.square(at.z - lair.getZ()) <= reach * reach;
    }

    /** Those the fight is with: everyone in its waters but spectators and those in creative. */
    List<ServerPlayer> crew(ServerLevel level) {
        return level.players().stream()
                .filter(player -> !player.isSpectator()
                        && !player.isCreative()
                        && player.isAlive()
                        && covers(level, player.position()))
                .toList();
    }

    /**
     * The pods it feels: working ones with a player minding them. One that is dry, wrecked or parked with nobody in it
     * is dead to it. So is one on a cable, which goes where its tower goes: of a pair it is the tower that the water
     * carries and the coils hold, and what it tows follows on the line.
     */
    private static List<PodEntity> pods(List<ServerPlayer> crew) {
        return aboard(crew).filter(UndertowFight::feels).toList();
    }

    /** The pods with someone of {@code crew} aboard. */
    private static Stream<PodEntity> aboard(List<ServerPlayer> crew) {
        return crew.stream()
                .map(Entity::getVehicle)
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast)
                .distinct();
    }

    private static boolean feels(PodEntity pod) {
        return !pod.isRemoved()
                && !Wrecks.isWreck(pod)
                && !PodTowing.isTowed(pod)
                && PodEvents.isPowered(pod)
                && PodSeats.onWatch(pod) != null;
    }

    /** One tick. False once it is over: it has been driven down, or has slept. */
    boolean tick(ServerLevel level) {
        if (phase == Phase.SINKS) {
            // It is over, whoever is there to see it: nobody who comes back finds it again.
            body.sink();
            return ++since < UndertowTuning.DEFAULT.sinkTicks();
        }
        List<ServerPlayer> crew = crew(level);
        if (crew.isEmpty()) {
            vanish();
            held = null;
            return ++empty < UndertowTuning.DEFAULT.sleepTicks();
        }
        if (empty > 0) {
            // They have come back, or the server has: it warns again before it does anything.
            empty = 0;
            passed.clear();
            hunted = null;
            begin(Phase.STIRS);
            UndertowSound.stir(level, Vec3.atCenterOf(lair));
        }
        List<PodEntity> pods = pods(crew);
        if (phase == Phase.STIRS || phase == Phase.DRAWS) {
            teach(level, crew);
        }
        if (since == 0) {
            tellOf(crew, pods);
        }
        showNear(crew);
        Map<Entity, Signs> signs = new HashMap<>();
        boolean goesOn = act(level, crew, pods, signs);
        signs.forEach(UndertowSigns::show);
        showNothingBut(signs.keySet());
        since++;
        return goesOn;
    }

    private boolean act(ServerLevel level, List<ServerPlayer> crew, List<PodEntity> pods, Map<Entity, Signs> signs) {
        UndertowTuning tuning = UndertowTuning.DEFAULT;
        switch (phase) {
            case STIRS -> {
                int left = tuning.stirTicks() - since;
                pods.forEach(pod -> signs.put(pod, new Signs(Does.STIRS, Vec3.ZERO, 0, seconds(left))));
                if (left <= 0) {
                    begin(Phase.CIRCLES);
                }
            }
            case CIRCLES -> {
                body.circle(focus(level, crew, pods));
                if (since >= tuning.circleTicks() && since % LOOK_TICKS == 0) {
                    lieStill(level, pods);
                }
                turn++;
                if (phase == Phase.CIRCLES && ++vain >= tuning.vainTicks() && turns(level, pods)) {
                    // Picks the next pod at once, to warn its crew: anew each time it is their turn.
                    focus(level, crew, pods);
                    tellAboard(
                            crew,
                            pods.stream()
                                    .filter(pod -> pod.getUUID().equals(hunted))
                                    .toList(),
                            line("turns"));
                }
                if (phase == Phase.CIRCLES && (since - tuning.circleTicks()) % UNSEEN_TICKS == UNSEEN_TICKS / 6) {
                    // Of two or more it may swim round one in the open: rock does not hide that one,
                    // nor one that its drill holds.
                    LoadedBlocks blocks = new LoadedBlocks(level);
                    tellAboard(
                            crew,
                            pods.stream()
                                    .filter(pod -> pods.size() < 2 || (!pod.drilling() && !canReach(blocks, pod)))
                                    .toList(),
                            line("circles"));
                }
            }
            case DRAWS -> draw(level, crew, pods, signs);
            case COILS -> squeeze(level, crew, signs);
            case LURED -> {
                if (since >= LURE_TICKS || lure == null || !DrawSources.isSounding(level, lure)) {
                    if (lure != null) {
                        DrawSources.removeDecoy(level, lure);
                    }
                    lure = null;
                    begin(Phase.CIRCLES);
                }
            }
            case THRASHES -> thrash(level, crew, pods, signs);
            // Its own way down is not of the crew's making: see tick.
            case SINKS -> {}
        }
        return true;
    }

    private void begin(Phase next) {
        phase = next;
        // The tick that began it counts one up at its end.
        since = -1;
        idle = 0;
        thrown.clear();
        struckRock.clear();
        if (next != Phase.COILS) {
            held = null;
        }
        if (next != Phase.CIRCLES && next != Phase.DRAWS) {
            huntAnew();
        }
    }

    private void huntAnew() {
        vain = 0;
        turn = 0;
        drew = false;
    }

    /**
     * It has swum round one pod in vain: behind rock, at its drill, or gone at each draw. True when it turns to another
     * that its water can reach, which {@link #focus} then picks, and circles as long as before any draw. One in reach
     * keeps its turn until it has lain down to draw it once, or has looked from all round it. With no other in reach it
     * swims on as it does round a lone pod, and looks again soon.
     */
    private boolean turns(ServerLevel level, List<PodEntity> pods) {
        vain = UndertowTuning.DEFAULT.circleTicks();
        UUID left = hunted;
        if (lure != null || left == null || pods.size() < 2) {
            return false;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        Set<UUID> others = new HashSet<>();
        for (PodEntity pod : pods) {
            if (!pod.getUUID().equals(left) && canReach(blocks, pod)) {
                others.add(pod.getUUID());
            }
        }
        if (others.isEmpty()) {
            return false;
        }
        if (!drew
                && turn < UndertowTuning.DEFAULT.circleTicks() + body.roundTicks()
                && pods.stream().anyMatch(pod -> pod.getUUID().equals(left) && canReach(blocks, pod))) {
            // It may not yet have come by the one side from which it sees this one. The limit is for one that it sees
            // only from beside another pod, where it never lies down.
            return false;
        }
        // One out of reach is passed over too, or it would swim round that one next.
        pods.stream().map(Entity::getUUID).filter(id -> !others.contains(id)).forEach(passed::add);
        passed.addLast(left);
        if (passed.containsAll(others)) {
            // The oldest of them comes back, or one out of reach that was passed over longer ago would be next.
            passed.stream().filter(others::contains).findFirst().ifPresent(passed::remove);
        }
        huntAnew();
        begin(Phase.CIRCLES);
        return true;
    }

    /** Whether it could lie down somewhere on its circle round {@code pod} and carry it from there. */
    private boolean canReach(LoadedBlocks blocks, PodEntity pod) {
        Vec3 middle = pod.getBoundingBox().getCenter();
        return !pod.drilling()
                && isInWater(pod)
                && body.circleRound(middle).stream()
                        .map(place -> onFloor(blocks, place, 0))
                        .anyMatch(lying -> lying.distanceTo(middle)
                                        < UndertowTuning.DEFAULT.draw().reach()
                                && isOpen(blocks, lying, middle));
    }

    /**
     * What it circles: a decoy that sounds, else a pod that drills, else the nearest pod, else the nearest swimmer. A
     * pod it has passed over comes after every other, the longest ago first.
     */
    private Vec3 focus(ServerLevel level, List<ServerPlayer> crew, List<PodEntity> pods) {
        lure = decoy(level);
        if (lure != null) {
            return lure;
        }
        Vec3 from = body.centre();
        Comparator<Entity> nearest = Comparator.comparingDouble(one -> one.distanceToSqr(from));
        if (hunted != null && pods.stream().noneMatch(one -> one.getUUID().equals(hunted))) {
            // It has left, and with that gives up its turn: one that is back at once would else begin a new one each
            // time. The next has a turn of its own. Not at each change of the nearest, or no turn would end.
            passed.addLast(hunted);
            huntAnew();
        }
        List<UUID> order = List.copyOf(passed);
        Optional<PodEntity> pod = pods.stream()
                .min(Comparator.comparingInt((PodEntity one) -> order.indexOf(one.getUUID()))
                        .thenComparing(one -> !one.drilling())
                        .thenComparing(nearest));
        hunted = pod.map(Entity::getUUID).orElse(null);
        return pod.<Entity>map(one -> one)
                .or(() -> crew.stream().min(nearest).map(player -> player))
                .map(one -> one.getBoundingBox().getCenter())
                .orElse(from);
    }

    private @Nullable Vec3 decoy(ServerLevel level) {
        Vec3 sounding = DrawSources.noiseTarget(level, body.centre(), NOWHERE);
        return sounding != NOWHERE && covers(level, sounding) ? sounding : null;
    }

    /**
     * The circle is over: it lies down round a decoy, or on the floor where the nearest thick part of its body has open
     * water to a pod, and draws from there. With rock between it and every pod it swims on, and looks again soon.
     * Round a pod deep in its bore it swims under the floor: a part that is in rock there is looked at again from the
     * height of the pod it would draw, or one in the open beside that bore would never be drawn.
     */
    private void lieStill(ServerLevel level, List<PodEntity> pods) {
        if (lure != null) {
            body.coil(
                    new AABB(lure, lure).inflate(1),
                    UndertowTuning.DEFAULT.coil().coils());
            begin(Phase.LURED);
            return;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        double nearest = UndertowTuning.DEFAULT.draw().reach();
        double least = UndertowTuning.DEFAULT.draw().least();
        Vec3 best = null;
        double bestRise = 0;
        UUID drawn = null;
        for (PodEntity pod : pods) {
            Vec3 middle = pod.getBoundingBox().getCenter();
            double rise = Math.max(0, middle.y - body.centre().y);
            for (Vec3 point : body.thick()) {
                Vec3 lying = onFloor(blocks, point, rise);
                double away = lying.distanceTo(middle);
                // Its tail may still trail over the pod it has just let go of.
                if (away < nearest
                        && pods.stream()
                                .noneMatch(one ->
                                        lying.distanceTo(one.getBoundingBox().getCenter()) < least)
                        && isInWater(pod)
                        && isOpen(blocks, lying, middle)) {
                    nearest = away;
                    best = lying;
                    bestRise = rise;
                    drawn = pod.getUUID();
                }
            }
        }
        if (best != null) {
            double rise = bestRise;
            body.lieDown(point -> onFloor(blocks, point, rise));
            mouth = best;
            // The end of its body may still lie by the pod before, and draw at that one.
            drew |= drawn != null && drawn.equals(hunted);
            UndertowSound.draw(level, mouth);
            begin(Phase.DRAWS);
        }
    }

    /**
     * Where its middle line lies over the rock under {@code point}: half its girth is sunk in the silt. A charge bursts
     * where it lands, so what lies on the floor can be hit. A point in rock is looked at again {@code rise} blocks up;
     * one that is in rock there too, or with none near under it, stays.
     */
    private static Vec3 onFloor(LoadedBlocks blocks, Vec3 point, double rise) {
        Vec3 from = isRock(blocks, BlockPos.containing(point)) ? point.add(0, rise, 0) : point;
        BlockPos.MutableBlockPos at = BlockPos.containing(from).mutable();
        for (int down = 0; down < DEEPEST_FALL; down++) {
            if (isRock(blocks, at)) {
                return down == 0 ? point : new Vec3(point.x, at.getY() + 1 + OVER_FLOOR, point.z);
            }
            at.move(0, -1, 0);
        }
        return point;
    }

    private static boolean isRock(LoadedBlocks blocks, BlockPos at) {
        return !blocks.getBlockState(at).getCollisionShape(blocks, at).isEmpty();
    }

    /** Whether only water and air lie between {@code from} and {@code to}, both out of the rock. */
    private static boolean isOpen(LoadedBlocks blocks, Vec3 from, Vec3 to) {
        return !isRock(blocks, BlockPos.containing(from))
                && blocks.clip(new ClipContext(
                                        from,
                                        to,
                                        ClipContext.Block.COLLIDER,
                                        ClipContext.Fluid.NONE,
                                        CollisionContext.empty()))
                                .getType()
                        == HitResult.Type.MISS;
    }

    /** Whether the water between its mouth and {@code one} moves, if they are in it. */
    private boolean isInReach(Entity one) {
        double reach = UndertowTuning.DEFAULT.draw().reach();
        return isInWater(one) && one.getBoundingBox().getCenter().distanceToSqr(mouth) <= reach * reach;
    }

    /** Whether the middle of {@code one} is in water: in a dry hole of the floor its water carries nothing. */
    private static boolean isInWater(Entity one) {
        return one.level()
                .getFluidState(BlockPos.containing(one.getBoundingBox().getCenter()))
                .is(FluidTags.WATER);
    }

    private void draw(ServerLevel level, List<ServerPlayer> crew, List<PodEntity> pods, Map<Entity, Signs> signs) {
        UndertowTuning.Draw tuning = UndertowTuning.DEFAULT.draw();
        LoadedBlocks blocks = new LoadedBlocks(level);
        idle++;
        vain++;
        turn++;
        for (PodEntity pod : pods) {
            if (!isInReach(pod)) {
                continue;
            }
            Vec3 flow = toMouth(pod).scale(tuning.pull());
            if (pod.drilling() || !isOpen(blocks, mouth, pod.getBoundingBox().getCenter())) {
                signs.put(pod, flowing(pod, Does.SHELTERED, flow, 0));
                continue;
            }
            idle = 0;
            if (since < tuning.siltTicks()) {
                signs.put(pod, flowing(pod, Does.DRIFTS, flow, seconds(tuning.siltTicks() - since)));
                continue;
            }
            if (Math.sqrt(pod.getBoundingBox().distanceToSqr(mouth)) <= tuning.grasp()) {
                take(level, pod);
                return;
            }
            huntAnew();
            if (carry(level, pod, flow)) {
                // It sees the mouth over the lip of a hollow, such as a charge's: the water lifts it out as it falls.
                carry(level, pod, new Vec3(0, LIFT, 0));
                pod.setDeltaMovement(pod.getDeltaMovement().multiply(1, 0, 1));
            }
            signs.put(pod, flowing(pod, Does.PULLS, flow, 0));
        }
        swimmers(blocks, crew, signs, since < tuning.siltTicks() ? Does.DRIFTS : Does.PULLS, 1);
        if (since >= tuning.siltTicks() + tuning.ticks() || idle > IDLE_DRAW_TICKS) {
            begin(Phase.CIRCLES);
        }
    }

    /** The water carries people on foot too: their own client moves them by the sign's flow. */
    private void swimmers(
            LoadedBlocks blocks, List<ServerPlayer> crew, Map<Entity, Signs> signs, Does does, int toward) {
        double pull = UndertowTuning.DEFAULT.draw().pull();
        for (ServerPlayer person : crew) {
            if (!person.isPassenger()
                    && isInReach(person)
                    && isOpen(blocks, mouth, person.getBoundingBox().getCenter())) {
                signs.put(
                        person,
                        flowing(
                                person,
                                does,
                                across(mouth.subtract(person.position())).scale(toward * pull),
                                0));
            }
        }
    }

    /** The sign of a flow, written anew only every {@link #FLOW_TICKS}, so that a steady current is not sent on. */
    private Signs flowing(Entity one, Does does, Vec3 flow, int seconds) {
        Signs before = UndertowSigns.of(one);
        return before.does() == does && since % FLOW_TICKS != 0 ? before : new Signs(does, flow, 0, seconds);
    }

    /** The way to its mouth: across the floor for a pod that stands on it, and down as well for one that hovers. */
    private Vec3 toMouth(PodEntity pod) {
        Vec3 way = mouth.subtract(pod.getBoundingBox().getCenter());
        return pod.onGround() ? across(way) : way.normalize();
    }

    private static Vec3 across(Vec3 way) {
        return new Vec3(way.x, 0, way.z).normalize();
    }

    /**
     * Carries {@code pod} by {@code flow}, one axis at a time, as far as rock lets it: {@code Entity.move} would forget
     * that the pod stands on the ground. Never into lava or a chunk that is not loaded: there the water leaves it. True
     * when rock stopped it; another pod in the way stops it too, and is no rock.
     */
    private static boolean carry(ServerLevel level, PodEntity pod, Vec3 flow) {
        boolean stopped = false;
        for (Vec3 step : new Vec3[] {new Vec3(flow.x, 0, 0), new Vec3(0, 0, flow.z), new Vec3(0, flow.y, 0)}) {
            if (step.equals(Vec3.ZERO)) {
                continue;
            }
            AABB there = pod.getBoundingBox().move(step);
            if (!isSafe(level, there)) {
                continue;
            }
            if (level.noCollision(pod, there)) {
                pod.setPos(pod.position().add(step));
            } else {
                stopped |= !level.noBlockCollision(pod, there);
            }
        }
        return stopped;
    }

    private static boolean isSafe(ServerLevel level, AABB there) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos at : BlockPos.betweenClosed(there)) {
            if (!LoadedBlocks.isLoaded(level, at) || blocks.getFluidState(at).is(FluidTags.LAVA)) {
                return false;
            }
        }
        return true;
    }

    private void take(ServerLevel level, PodEntity pod) {
        Vec3 up = new Vec3(0, LIFT, 0);
        Vec3 at = level.noCollision(pod, pod.getBoundingBox().move(up))
                ? pod.position().add(up)
                : pod.position();
        begin(Phase.COILS);
        held = new Held(pod.getUUID(), at, UndertowTuning.DEFAULT.coil().coils(), 0, 0, 0, false);
        body.coil(pod.getBoundingBox(), held.coils());
        UndertowSound.coil(level, pod.position());
    }

    /** One tick of its hold: the pod is kept where it is, the drill key cuts, and after the grace it crushes. */
    private void squeeze(ServerLevel level, List<ServerPlayer> crew, Map<Entity, Signs> signs) {
        UndertowTuning.Coil tuning = UndertowTuning.DEFAULT.coil();
        Held grip = held;
        // entity-query: the id of a pod that was here a tick ago; one that has left its chunk is held no more
        if (grip == null || !(level.getEntity(grip.pod()) instanceof PodEntity pod) || Wrecks.isWreck(pod)) {
            begin(Phase.CIRCLES);
            return;
        }
        // Leaving the seat, or a dry tank, is no cheaper than cutting: it goes on crushing until it has felt nothing
        // for a while, and what it then lets go of has cost it nothing.
        int numb = feels(pod) ? 0 : grip.numb() + 1;
        if (numb >= tuning.numbTicks() || !covers(level, pod.position())) {
            begin(Phase.CIRCLES);
            return;
        }
        pod.setDeltaMovement(Vec3.ZERO);
        pod.setPos(grip.at());
        int cut = drills(pod) ? grip.cut() + 1 : grip.cut();
        int coils = grip.coils();
        if (grip.pried() || cut >= tuning.cutTicks()) {
            cut = 0;
            coils--;
            if (!grip.pried()) {
                // The drill's work costs what drilling does; the arm's does not.
                PodFuel.drain(pod, tuning.cutLitres(), PodTuning.DEFAULT.fuel().urgentFuelPercent());
            }
            UndertowSound.cut(level, pod.position());
        }
        held = new Held(grip.pod(), grip.at(), coils, cut, grip.ticks() + 1, numb, false);
        if (coils <= 0) {
            blow(level, crew, "undertow_cut_free");
            if (phase != Phase.SINKS) {
                begin(Phase.CIRCLES);
            }
            return;
        }
        int crushing = grip.ticks() - tuning.graceTicks();
        signs.put(pod, new Signs(Does.COILS, Vec3.ZERO, coils, seconds(-crushing)));
        if (crushing >= 0 && crushing % tuning.crushTicks() == 0) {
            UndertowSound.crush(level, pod.position());
            HullLosses.take(pod, HullCause.UNDERTOW, pod.maxHull() * tuning.hullShare());
        }
    }

    /** Whether the pilot holds a key that drills: in a coil it bites the coil, whatever lies round the pod. */
    private static boolean drills(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return false;
        }
        Input input = pilot.getLastClientInput();
        return input.sprint() || input.forward();
    }

    /** Takes one coil off {@code pod}, as the operator's arm does. False when it holds none. */
    boolean pry(PodEntity pod) {
        if (held == null || !held.pod().equals(pod.getUUID())) {
            return false;
        }
        // The next tick takes it off, with what follows from the last of them.
        held = new Held(held.pod(), held.at(), held.coils(), held.cut(), held.ticks(), held.numb(), true);
        return true;
    }

    /**
     * Whether a blast of {@code volume} is near enough to its body to reach it. It hurts it only while it lies still:
     * one that swims slides off the blast, or a charge on any old mark would do, so long is its body.
     */
    boolean struckBy(ServerLevel level, AABB volume) {
        boolean still = mouth().isPresent();
        double off = body.distanceTo(volume);
        if (off > UndertowTuning.DEFAULT.will().blastReach()) {
            if (still && off <= UndertowTuning.DEFAULT.draw().reach()) {
                crew(level).forEach(player -> tell(player, line("short")));
            }
            return false;
        }
        if (!still) {
            if (phase == Phase.CIRCLES) {
                crew(level).forEach(player -> tell(player, line("swims")));
            }
            return true;
        }
        mouth = body.nearest(volume.getCenter());
        UndertowSound.hurt(level, mouth);
        blow(level, crew(level), "undertow_struck");
        if (phase != Phase.SINKS) {
            begin(Phase.THRASHES);
            // Not inside a tick of its own, so none counts this one up.
            since = 0;
        }
        return true;
    }

    /** The water goes out from it: first the warning, then the throw, and rock at the end of it costs hull. */
    private void thrash(ServerLevel level, List<ServerPlayer> crew, List<PodEntity> pods, Map<Entity, Signs> signs) {
        UndertowTuning.Thrash tuning = UndertowTuning.DEFAULT.thrash();
        LoadedBlocks blocks = new LoadedBlocks(level);
        boolean throwing = since >= tuning.warnTicks();
        if (since == tuning.warnTicks()) {
            UndertowSound.thrown(level, mouth);
        }
        for (PodEntity pod : pods) {
            if (!isInReach(pod)) {
                continue;
            }
            Vec3 away = across(pod.position().subtract(mouth));
            if (pod.drilling() || !isOpen(blocks, mouth, pod.getBoundingBox().getCenter())) {
                Vec3 by = away.scale(throwing ? tuning.speed() : tuning.speed() / 4);
                signs.put(pod, flowing(pod, Does.SHELTERED, by, 0));
            } else if (!throwing) {
                Vec3 out = away.scale(tuning.speed() / 4);
                signs.put(pod, flowing(pod, Does.GATHERS, out, seconds(tuning.warnTicks() - since)));
            } else if (!struckRock.contains(pod.getUUID())) {
                Vec3 flow = away.scale(tuning.speed());
                Vec3 before = pod.position();
                boolean stopped = carry(level, pod, flow);
                double run = thrown.merge(pod.getUUID(), pod.position().distanceTo(before), Double::sum);
                signs.put(pod, flowing(pod, Does.THROWS, flow, 0));
                if (stopped) {
                    struckRock.add(pod.getUUID());
                    strikeRock(level, pod, tuning.cost(run));
                }
            }
        }
        if (throwing) {
            swimmers(blocks, crew, signs, Does.THROWS, -1);
        }
        if (since >= tuning.warnTicks() + tuning.throwTicks()) {
            begin(Phase.CIRCLES);
        }
    }

    private static void strikeRock(ServerLevel level, PodEntity pod, float share) {
        if (share > 0) {
            UndertowSound.wall(level, pod.position());
            HullLosses.take(pod, HullCause.UNDERTOW, pod.maxHull() * share);
            for (Entity rider : pod.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    tell(player, line("wall"));
                }
            }
        }
    }

    /** One blow for every charter there that is not done with it; done with all of them, it sinks. */
    private void blow(ServerLevel level, List<ServerPlayer> crew, String line) {
        if (crew.isEmpty()) {
            return;
        }
        MinecraftServer server = level.getServer();
        int whole = UndertowTuning.DEFAULT.will().whole(podsThere(crew));
        float share = 1f / whole;
        boolean over = true;
        boolean strangersHere = false;
        Map<CharterId, Integer> left = new HashMap<>();
        for (ServerPlayer player : crew) {
            Optional<CharterId> charter =
                    Charters.readableCharterOf(server, player.getUUID()).map(Charter::id);
            if (charter.isEmpty()) {
                strangersHere = true;
            } else if (!left.containsKey(charter.get())) {
                CharterId id = charter.get();
                UndertowData.update(
                        server, id, record -> new UndertowData.Record(add(record.driven(), share), record.heard()));
                float driven = UndertowData.of(server, id).driven();
                left.put(id, blowsLeft(driven, whole));
                over &= driven >= 1;
            }
        }
        if (strangersHere) {
            strangers = add(strangers, share);
            over &= strangers >= 1;
        }
        if (over) {
            finish(level, crew);
            return;
        }
        int most = Math.max(
                left.values().stream().mapToInt(Integer::intValue).max().orElse(0),
                strangersHere ? blowsLeft(strangers, whole) : 0);
        for (ServerPlayer player : crew) {
            int theirs = Charters.readableCharterOf(server, player.getUUID())
                    .map(charter -> left.getOrDefault(charter.id(), 0))
                    .orElse(0);
            // A crew that is done with it fights on for the others: it is told what is left for them.
            tell(player, Component.translatable("creature.deepcharter." + line, theirs > 0 ? theirs : most));
        }
    }

    private static float add(float driven, float share) {
        float sum = driven + share;
        return sum >= WHOLE ? 1f : sum;
    }

    private static int blowsLeft(float driven, int whole) {
        return Mth.ceil((1 - driven) * whole - 0.01f);
    }

    /** Every pod with someone aboard counts, a dry one too: a crew does not make it weaker by running out of fuel. */
    private static int podsThere(List<ServerPlayer> crew) {
        return (int) aboard(crew).count();
    }

    private void finish(ServerLevel level, List<ServerPlayer> crew) {
        begin(Phase.SINKS);
        vanish();
        // Not only at the end of its sinking: a server that stops meanwhile must not find it awake.
        UndertowData.setAwake(level.getServer(), GlobalPos.of(level.dimension(), lair), false);
        UndertowSound.sink(level, body.centre());
        for (ServerPlayer player : crew) {
            boolean signedOn = Charters.readableCharterOf(level.getServer(), player.getUUID())
                    .isPresent();
            player.sendSystemMessage(line(signedOn ? "over" : "over_no_charter"));
        }
    }

    /**
     * A phase has begun: each person is told what they can do about it, but for those who read it on the pod's gauges
     * already.
     */
    private void tellOf(List<ServerPlayer> crew, List<PodEntity> pods) {
        for (ServerPlayer player : crew) {
            PodEntity pod = player.getVehicle() instanceof PodEntity ridden && pods.contains(ridden) ? ridden : null;
            if (pod == null || !readsGauges(pod, player)) {
                Component line = pod == null ? footLine() : seatLine(pod, player);
                if (line != null) {
                    // action-bar: creature.deepcharter.undertow_stirs creature.deepcharter.undertow_pulls
                    // action-bar: creature.deepcharter.undertow_ping creature.deepcharter.undertow_fire
                    // action-bar: creature.deepcharter.undertow_pulls_pod creature.deepcharter.undertow_gathers
                    // action-bar: creature.deepcharter.undertow_coils creature.deepcharter.undertow_cut
                    // action-bar: creature.deepcharter.undertow_arm
                    player.sendOverlayMessage(line);
                }
            }
        }
    }

    /** Tells everyone aboard one of {@code pods}. */
    private static void tellAboard(List<ServerPlayer> crew, List<PodEntity> pods, Component line) {
        crew.stream()
                .filter(player -> player.getVehicle() instanceof PodEntity pod && pods.contains(pod))
                // action-bar: creature.deepcharter.undertow_circles creature.deepcharter.undertow_turns
                .forEach(player -> tell(player, line));
    }

    /** Whether {@code player} sees the pod's gauges, and the deep has not begun to take the plate that warns. */
    private static boolean readsGauges(PodEntity pod, ServerPlayer player) {
        return PodSeat.showsPodStatus(pod, player) && SignalDecay.isPlateSound(pod);
    }

    private @Nullable Component footLine() {
        return switch (phase) {
            case STIRS -> line("stirs");
            case DRAWS -> line("pulls");
            case CIRCLES, COILS, LURED, THRASHES, SINKS -> null;
        };
    }

    private @Nullable Component seatLine(PodEntity pod, ServerPlayer player) {
        boolean flies = pod.getControllingPassenger() == player;
        boolean coiled = held != null && held.pod().equals(pod.getUUID());
        return switch (phase) {
            case STIRS -> line("stirs");
            case DRAWS, COILS -> {
                if (coiled) {
                    yield flies
                            ? Component.translatable(
                                    "creature.deepcharter.undertow_cut", Component.keybind("key.sprint"))
                            : PodSeat.isOperator(pod, player)
                                    ? Component.translatable(
                                            "creature.deepcharter.undertow_arm", Component.keybind("key.attack"))
                                    : line("coils");
                }
                yield flies ? line("pulls_pod") : line(PodSeat.isOperator(pod, player) ? "fire" : "ping");
            }
            case THRASHES -> flies ? line("gathers") : null;
            case CIRCLES, LURED, SINKS -> null;
        };
    }

    private static Component line(String name) {
        return Component.translatable("creature.deepcharter.undertow_" + name);
    }

    /**
     * Tells {@code player} something in passing: on the action bar, but in the chat for one who reads the pod's gauges.
     * Their eyes are on the plate, the bar has their own charge's countdown, and the chat keeps the count of blows.
     */
    static void tell(ServerPlayer player, Component line) {
        if (player.getVehicle() instanceof PodEntity pod && readsGauges(pod, player)) {
            player.sendSystemMessage(line);
        } else {
            // action-bar: creature.deepcharter.undertow_struck creature.deepcharter.undertow_cut_free
            // action-bar: creature.deepcharter.undertow_circles creature.deepcharter.undertow_swims
            // action-bar: creature.deepcharter.undertow_turns
            // action-bar: creature.deepcharter.undertow_wall creature.deepcharter.undertow_short
            player.sendOverlayMessage(line);
        }
    }

    /**
     * Whoever meets it for the first time is told once what it is and what to do, whoever woke it and however long ago:
     * a late joiner, a second crew, one that is back after a restart. The others hear how far down it is.
     */
    private void teach(ServerLevel level, List<ServerPlayer> crew) {
        int whole = UndertowTuning.DEFAULT.will().whole(podsThere(crew));
        for (ServerPlayer player : crew) {
            boolean stirs = phase == Phase.STIRS && since == 0;
            boolean lesson = ReadMarks.isReadable(player) && !ReadMarks.isRead(player, FIRST_MARK);
            if (!lesson && !stirs) {
                continue;
            }
            float driven = Charters.readableCharterOf(level.getServer(), player.getUUID())
                    .map(charter ->
                            UndertowData.of(level.getServer(), charter.id()).driven())
                    .orElse(strangers);
            if (driven >= 1) {
                continue;
            }
            if (lesson) {
                ReadMarks.mark(player, FIRST_MARK);
            }
            player.sendSystemMessage(Component.translatable(
                    lesson ? "creature.deepcharter.undertow_wakes" : "creature.deepcharter.undertow_back",
                    blowsLeft(driven, whole)));
        }
    }

    private void showNothingBut(Set<Entity> now) {
        signed.stream().filter(one -> !now.contains(one)).forEach(one -> UndertowSigns.show(one, Signs.NONE));
        signed = now;
    }

    /** Every pod in its waters with someone aboard knows that it is awake, a dry one too. */
    private void showNear(List<ServerPlayer> crew) {
        Set<Entity> now = new HashSet<>(aboard(crew).toList());
        near.stream().filter(pod -> !now.contains(pod)).forEach(pod -> UndertowSigns.setNear(pod, false));
        now.forEach(pod -> UndertowSigns.setNear(pod, true));
        near = now;
    }

    /** The fight is over or its lair is left: nobody carries a sign of it. */
    void vanish() {
        showNothingBut(Set.of());
        showNear(List.of());
    }

    private static int seconds(int ticks) {
        return Math.max(0, Math.ceilDiv(ticks, TICKS_PER_SECOND));
    }

    /** The parts of its body within {@code range} blocks of {@code from}, as a ping shows them. */
    List<UndertowSigns.Part> seenFrom(Vec3 from, double range) {
        UndertowTuning.Body tuning = UndertowTuning.DEFAULT.body();
        List<Vec3> points = body.points();
        List<UndertowSigns.Part> seen = new ArrayList<>();
        boolean joined = false;
        for (int i = 0; i < points.size(); i++) {
            double girth = tuning.girthAt(i);
            boolean near = points.get(i).distanceTo(from) <= range + girth;
            if (near) {
                seen.add(new UndertowSigns.Part(points.get(i), (float) girth, joined));
            }
            joined = near;
        }
        return seen;
    }
}
