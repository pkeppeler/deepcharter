package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2774: a pod wider than its tower was wedged as soon as the tower flew nearer to a wall than
 * half the towed pod's width, because it was offered only the places its tower's own middle had been. Every size of
 * tower takes a wreck of every size through bores just wide enough for the two, with the tower in the middle, half way
 * to the walls and at them: up a shaft, along a tunnel, and from a tunnel up a shaft and out over its lip.
 */
public class TowTightBoreTest {
    /** Where the lanes are cut in layer 1, one for each pair, side by side along z (TestSiteTable). */
    private static final int X = 16400;

    private static final int Z = 15000;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    /** Blocks from one lane to the next: the widest bore, 4, and the rock between two. */
    private static final int LANE = 6;
    /** The lane's length along x, its shaft's first column, the rock over the tunnel's floor and the air above. */
    private static final int LENGTH = 40;

    private static final int SHAFT_AT = 19;
    private static final int ROCK = 20;
    private static final int AIR = 14;
    /** The room with a shaft too narrow for the tow, north of the lanes. */
    private static final int NARROW_Z = Z - 16;
    /** The hall with a wall that a tow is hooked across the end of, north of that room. */
    private static final int CORNER_Z = NARROW_Z - 32;
    /** Two sites of a tug and its tow with a whole wall between them, north of that hall. */
    private static final int SLANT_Z = CORNER_Z - 32;

    private static final int LAID_Z = SLANT_Z - 32;
    /** Ticks its tug waits with the line strained: the pilot is told at once and once more. */
    private static final int NARROW_WAIT = TowTuning.DEFAULT.stuckRepeatTicks() + 50;
    /** Blocks a tick the tower flies: as fast as a rotor climbs. */
    private static final double SPEED = PodTuning.DEFAULT.movement().maxClimbSpeed();
    /** Ticks the wreck has to come to the line once the tower has stopped. */
    private static final int SETTLE = 20;
    /** Share of the room beside it that the tower leaves the middle by: none, half, all but a hair of it. */
    private static final double[] SHARES = {0, 0.5, 0.999};

    /** Where the tower is in the bore, as shares of the room it has: along x and z both ways, and up from the floor. */
    private record Offset(double x, double y, double z) {
        String words() {
            double most = Math.max(Math.abs(x), Math.max(y, Math.abs(z)));
            return most == 0 ? "middle" : most < 0.9 ? "half" : "wall";
        }
    }

    private enum Route {
        SHAFT,
        TUNNEL,
        BEND;

        List<Offset> offsets() {
            List<Offset> all = new ArrayList<>();
            for (double a : SHARES) {
                for (double b : SHARES) {
                    switch (this) {
                        // Both signs, without the mirror images.
                        case SHAFT -> all.add(new Offset(0.0 - a, 0, b));
                        case TUNNEL -> all.add(new Offset(0, a, b));
                        case BEND -> {
                            all.add(new Offset(a, b, a));
                            all.add(new Offset(0.0 - a, b, a));
                        }
                    }
                }
            }
            return all.stream().distinct().toList();
        }
    }

    /** One flight through a lane. */
    private record Flight(Route route, Offset offset) {}

    /** A bore for one tower and one wreck, and the flights through it, one after another. */
    private static final class Lane {
        private final ServerLevel level;
        private final Chassis tower;
        private final Chassis wreck;
        private final int width;
        private final int height;
        private final int z;
        private final List<Flight> flights;
        final Map<String, TreeSet<String>> wedged = new LinkedHashMap<>();
        final List<String> problems = new ArrayList<>();
        /** The most blocks the wreck moved in a tick, by route, and how often it was more than one. */
        final Map<Route, Double> longest = new TreeMap<>();

        int leaps;
        /** The first of those, or nothing. */
        String leapt = "";
        /** Aboard the tower on every flight, if anyone is. */
        @Nullable
        MockPlayer pilot;

        private int flight;
        private int age;
        private int settled;
        private List<Vec3> way = List.of();
        private @Nullable PodEntity tug;
        private @Nullable PodEntity towed;

        Lane(ServerLevel level, int index, Chassis tower, Chassis wreck, List<Flight> flights) {
            this.level = level;
            this.tower = tower;
            this.wreck = wreck;
            this.flights = flights;
            width = Math.max(tower.boreWidth(), wreck.boreWidth());
            height = Math.max(tower.boreHeight(), wreck.boreHeight());
            z = Z + index * LANE;
        }

        void cut() {
            RoomCarver.carve(
                    level, X, X + LENGTH, FLOOR - 1, FLOOR + ROCK - 1, z, z + LANE - 1, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X, X + LENGTH, FLOOR + ROCK, FLOOR + ROCK + AIR, z, z + LANE - 1, Blocks.AIR);
            RoomCarver.carve(
                    level, X + 1, X + SHAFT_AT + width - 1, FLOOR, FLOOR + height - 1, z + 1, z + width, Blocks.AIR);
            RoomCarver.carve(
                    level,
                    X + SHAFT_AT,
                    X + SHAFT_AT + width - 1,
                    FLOOR,
                    FLOOR + ROCK - 1,
                    z + 1,
                    z + width,
                    Blocks.AIR);
        }

        boolean done() {
            return flight == flights.size();
        }

        /** The corners of the tower's way, its start first. */
        private List<Vec3> way(Route route, Offset offset) {
            double middle = z + 1 + width / 2.0;
            double aside = (width - tower.width()) / 2.0;
            double shaft = X + SHAFT_AT + width / 2.0 + offset.x * aside;
            double at = middle + offset.z * aside;
            double y = FLOOR + offset.y * (height - tower.height());
            double ahead = X + 1.5 + wreck.width() + tower.width() / 2.0;
            return switch (route) {
                case SHAFT -> List.of(new Vec3(shaft, FLOOR + 4, at), new Vec3(shaft, FLOOR + ROCK - 3, at));
                case TUNNEL ->
                    List.of(new Vec3(ahead, y, at), new Vec3(X + SHAFT_AT + width - tower.width() / 2.0 - 0.01, y, at));
                case BEND ->
                    List.of(
                            new Vec3(ahead, y, at),
                            new Vec3(shaft, y, at),
                            new Vec3(shaft, FLOOR + ROCK + 0.2, at),
                            new Vec3(X + LENGTH - 1, FLOOR + ROCK + 0.2, at));
            };
        }

        void tick() {
            if (done()) {
                return;
            }
            Flight now = flights.get(flight);
            if (tug == null) {
                way = way(now.route, now.offset);
                double middle = z + 1 + width / 2.0;
                double start = now.route == Route.SHAFT ? X + SHAFT_AT + width / 2.0 : X + 1.05 + wreck.width() / 2.0;
                PodEntity towing = spawn(level, tower, way.getFirst());
                PodEntity hanging = spawn(level, wreck, new Vec3(start, FLOOR, middle));
                // A tug with no hull is lost, not a wreck: it is towed as it is.
                if (!wreck.isTug()) {
                    hanging.damageHull(hanging.maxHull());
                }
                PodTowing.attach(towing, hanging);
                if (pilot != null) {
                    board(pilot, towing);
                }
                tug = towing;
                towed = hanging;
                age = 0;
                return;
            }
            PodEntity towing = tug;
            PodEntity hanging = Objects.requireNonNull(towed);
            boolean arrived = flyAlong(towing, way, ++age * SPEED);
            String wrong = look(now, towing, hanging, arrived);
            if (wrong.isEmpty() && !arrived) {
                return;
            }
            if (arrived && ++settled < SETTLE && wrong.isEmpty()) {
                return;
            }
            settled = 0;
            if (!wrong.isEmpty()) {
                wedged.computeIfAbsent(now.route.name(), key -> new TreeSet<>()).add(now.offset.words());
                problems.add(String.format(
                        Locale.ROOT, "%s tows %s, %s %s: %s", tower.id(), wreck.id(), now.route, now.offset, wrong));
            }
            clear();
            flight++;
        }

        /** What is wrong with the wreck now, or nothing. */
        private String look(Flight now, PodEntity towing, PodEntity hanging, boolean arrived) {
            Vec3 at = hanging.position();
            if (!level.noBlockCollision(hanging, hanging.getBoundingBox())) {
                return "in the rock at " + at;
            }
            if (Math.abs(at.z - (z + LANE / 2.0)) > LANE / 2.0) {
                return "in another bore at " + at;
            }
            double step = at.distanceTo(new Vec3(hanging.xo, hanging.yo, hanging.zo));
            longest.merge(now.route, step, Math::max);
            if (step > 1 + 1e-6) {
                leaps++;
                if (leapt.isEmpty()) {
                    leapt = String.format(
                            Locale.ROOT,
                            "%s tows %s, %s %s: leapt %.2f in a tick to %s",
                            tower.id(),
                            wreck.id(),
                            now.route,
                            now.offset,
                            step,
                            at);
                }
            }
            double gap = towing.position().distanceTo(at);
            if (!PodTowing.towed(towing).contains(hanging)) {
                return String.format(Locale.ROOT, "out of the line's reach, %.2f away at %s", gap, at);
            }
            double rope = TowTuning.DEFAULT.trailDistance(tower, wreck);
            if (arrived && settled == SETTLE - 1 && gap > rope + Math.max(0, wreck.width() - tower.width()) / 2 + 0.1) {
                return String.format(Locale.ROOT, "left %.2f away on a line of %.2f at %s", gap, rope, at);
            }
            if (now.route != Route.BEND
                    && level.clip(new ClipContext(
                                            towing.getBoundingBox().getCenter(),
                                            hanging.getBoundingBox().getCenter(),
                                            ClipContext.Block.COLLIDER,
                                            ClipContext.Fluid.NONE,
                                            hanging))
                                    .getType()
                            != HitResult.Type.MISS) {
                return "out of its tower's sight at " + at;
            }
            return "";
        }

        void clear() {
            if (tug != null) {
                tug.discard();
            }
            if (towed != null) {
                towed.discard();
            }
            tug = null;
            towed = null;
        }
    }

    /** Puts the tower {@code flown} blocks along {@code way}; true once it is at the end. */
    private static boolean flyAlong(PodEntity tower, List<Vec3> way, double flown) {
        tower.setDeltaMovement(Vec3.ZERO);
        double left = flown;
        for (int i = 1; i < way.size(); i++) {
            Vec3 leg = way.get(i).subtract(way.get(i - 1));
            if (left < leg.length()) {
                tower.setPos(way.get(i - 1).add(leg.normalize().scale(left)));
                return false;
            }
            left -= leg.length();
        }
        tower.setPos(way.getLast());
        return true;
    }

    private static PodEntity spawn(ServerLevel level, Chassis chassis, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void board(MockPlayer pilot, PodEntity pod) {
        pilot.teleportTo((ServerLevel) pod.level(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw new IllegalStateException("the pilot could not board " + pod);
        }
    }

    /**
     * Fills {@code pods} with a tug at {@code at}, {@code pilot} aboard, and the wrecked Hauler it tows, at
     * {@code lies}. Both pods go with the test.
     */
    private static void hookAWreck(
            GameTestHelper helper, ServerLevel level, PodEntity[] pods, Vec3 at, Vec3 lies, MockPlayer pilot) {
        pods[0] = spawn(level, Chassis.TUG, at);
        pods[1] = spawn(level, Chassis.HAULER, lies);
        TestCleanups.onFinish(helper, pods[0]::discard);
        TestCleanups.onFinish(helper, pods[1]::discard);
        pods[1].damageHull(pods[1].maxHull());
        PodTowing.attach(pods[0], pods[1]);
        board(pilot, pods[0]);
    }

    /** How often {@code pilot} was told that the tow is stuck. */
    static long toldStuck(MockPlayer pilot) {
        pilot.readSent();
        return pilot.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().startsWith("message.deepcharter.towing.stuck"))
                .count();
    }

    private static long chimes(MockPlayer pilot) {
        pilot.readSent();
        return pilot.soundsHeard().stream()
                .filter(DeepSound.UI_REFUSED.event().location()::equals)
                .count();
    }

    /** One chassis for each size of pod there is, the test mod's odd ones too. */
    private static List<Chassis> sizes() {
        Map<List<Float>, Chassis> sizes = new LinkedHashMap<>();
        PodRegistry.chassis().stream()
                .sorted(Comparator.comparingDouble(Chassis::width)
                        .thenComparingDouble(Chassis::height)
                        .thenComparing(Chassis::id))
                .forEach(chassis -> sizes.putIfAbsent(List.of(chassis.width(), chassis.height()), chassis));
        return List.copyOf(sizes.values());
    }

    /**
     * No wreck is left behind, in the rock or in another bore, whatever tows it and wherever in the bore its tower
     * flies, and none moves more than a block in a tick. No pilot aboard is told that their tow is stuck.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 6000)
    public void everyTowerBringsEveryWreckThroughATightBoreFromAnywhereInIt(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<Flight> flights = new ArrayList<>();
        for (Route route : Route.values()) {
            route.offsets().forEach(offset -> flights.add(new Flight(route, offset)));
        }
        List<Lane> lanes = new ArrayList<>();
        for (Chassis tower : sizes()) {
            for (Chassis wreck : sizes()) {
                lanes.add(new Lane(level, lanes.size(), tower, wreck, flights));
            }
        }
        List<BlockPos> chunks = new ArrayList<>();
        for (int x = X >> 4; x <= (X + LENGTH) >> 4; x++) {
            for (int z = Z >> 4; z <= (Z + lanes.size() * LANE) >> 4; z++) {
                chunks.add(new BlockPos(
                        Mth.clamp((x << 4) + 8, X, X + LENGTH),
                        FLOOR,
                        Mth.clamp((z << 4) + 8, Z, Z + lanes.size() * LANE)));
            }
        }
        List<MockPlayer> pilots = new ArrayList<>();
        for (Lane lane : lanes) {
            // The others fit wherever their tower does, and each player aboard costs seconds. But for the widest two
            // a taut line is all but out of the cable's reach, where one tick out of it is told.
            boolean atTheEnd = TowTuning.DEFAULT.trailDistance(lane.tower, lane.wreck)
                    > PodTowing.reach() - TowTuning.DEFAULT.reachSpare() - 0.01;
            boolean larger = lane.wreck.width() > lane.tower.width() || lane.wreck.height() > lane.tower.height();
            if (!larger && !atTheEnd) {
                continue;
            }
            MockPlayer pilot = MockPlayers.join(helper, "tight-bore-" + pilots.size());
            lane.pilot = pilot;
            pilots.add(pilot);
        }
        int[] ready = {0};
        int[] cut = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> ready[0]++);
        TestCleanups.onFinish(helper, () -> lanes.forEach(Lane::clear));
        TestTicks.each(helper, () -> {
            if (ready[0] < chunks.size()) {
                return;
            }
            if (cut[0] < lanes.size()) {
                lanes.get(cut[0]++).cut();
                return;
            }
            lanes.forEach(Lane::tick);
            if (!lanes.stream().allMatch(Lane::done)) {
                return;
            }
            for (Lane lane : lanes) {
                DeepCharter.LOGGER.info(String.format(
                        Locale.ROOT,
                        "[tow-bore] %s tows %s: wedged %s, longest step %s, leaps %s",
                        lane.tower.id(),
                        lane.wreck.id(),
                        lane.wedged,
                        lane.longest,
                        lane.leaps));
            }
            List<String> problems =
                    lanes.stream().flatMap(lane -> lane.problems.stream()).toList();
            problems.forEach(problem -> DeepCharter.LOGGER.info("[tow-bore] " + problem));
            expect(
                    helper,
                    problems.isEmpty(),
                    "%s of %s tows failed, the first: %s",
                    problems.size(),
                    lanes.size() * flights.size(),
                    problems.stream().limit(3).toList());
            for (Lane lane : lanes) {
                expect(helper, lane.leaps == 0, "%s leaps of a block or more, the first: %s", lane.leaps, lane.leapt);
                long told = lane.pilot == null ? 0 : toldStuck(lane.pilot);
                expect(
                        helper,
                        told == 0,
                        "%s tows %s: the pilot read %s times of a stuck tow that followed",
                        lane.tower.id(),
                        lane.wreck.id(),
                        told);
            }
            pilots.forEach(MockPlayer::leave);
            helper.succeed();
        });
    }

    /**
     * A tug climbs out of a room by a shaft that only it fits, beside a wide shaft with no way in from the room, and
     * comes out by the wall of a hall. The Hauler it tows stays in the room: it comes neither into the wide shaft, one
     * block of rock from the tug's, nor up into the hall. The pilot is told with a chime while the cable still reaches,
     * and again while it stays stuck there. Back down, as the line says, the Hauler follows the tug along the room; and
     * when it is stuck once more below a tug that climbs straight on, the pilot is told anew before the cable is out.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1200)
    public void aTowThatDoesNotFitStaysOutOfTheNextShaftAndThePilotIsToldWhileTheCableHolds(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        double middle = NARROW_Z + 4;
        // Off the floor, where the Hauler has no room: at a place on the path that is open the pod is put at once,
        // however far it is, and whether this one is on it hangs on which of the two pods ticks first.
        Vec3 foot = new Vec3(X + 3.5, FLOOR + 0.5, middle);
        Vec3 lies = new Vec3(foot.x + 7.5, FLOOR, middle);
        // The Hauler lies below the shaft by then, a block out of its line and still well within the cable's reach.
        Vec3 held = foot.add(0, Math.ceil(TowTuning.DEFAULT.trailDistance(Chassis.TUG, Chassis.HAULER)), 0);
        MockPlayer pilot = MockPlayers.join(helper, "narrow-shaft-pilot");
        PodEntity[] pods = {null, null};
        List<BlockPos> chunks = List.of(
                BlockPos.containing(foot),
                BlockPos.containing(foot).east(12),
                BlockPos.containing(foot).east(17));
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            RoomCarver.carve(level, X, X + 20, FLOOR - 1, FLOOR + 32, NARROW_Z, NARROW_Z + 7, LayerBlocks.PACKED_SHALE);
            // The room, the tug's own shaft, the wide one beside it, and the hall over the first.
            RoomCarver.carve(level, X + 1, X + 19, FLOOR, FLOOR + 3, NARROW_Z + 1, NARROW_Z + 6, Blocks.AIR);
            RoomCarver.carve(level, X + 3, X + 3, FLOOR + 4, FLOOR + 20, NARROW_Z + 3, NARROW_Z + 4, Blocks.AIR);
            RoomCarver.carve(level, X + 5, X + 9, FLOOR + 5, FLOOR + 18, NARROW_Z + 1, NARROW_Z + 6, Blocks.AIR);
            RoomCarver.carve(level, X + 3, X + 19, FLOOR + 21, FLOOR + 31, NARROW_Z + 1, NARROW_Z + 6, Blocks.AIR);
            hookAWreck(helper, level, pods, foot, lies, pilot);
        });
        int[] age = {0};
        double[] stuckAt = {Double.NaN};
        double[] farthest = {0};
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            PodEntity wreck = pods[1];
            if (tug == null) {
                return;
            }
            int tick = ++age[0];
            // Up until the line is strained, a wait there, on into the hall and along it, and back the same way, then
            // along the room and up again.
            Vec3 top = foot.add(0, 22, 0);
            Vec3 inTheHall = top.add(0, 0, -2.5);
            Vec3 along = inTheHall.add(14, 0, 0);
            List<Vec3> way =
                    List.of(foot, held, top, inTheHall, along, inTheHall, top, foot, foot.add(14, 0, 0), foot, top);
            double flown = tick * SPEED;
            double wait = NARROW_WAIT * SPEED;
            double toHeld = held.y - foot.y;
            flown = flown < toHeld ? flown : Math.max(toHeld, flown - wait);
            boolean arrived = flyAlong(tug, way, flown);
            expect(
                    helper,
                    level.noBlockCollision(wreck, wreck.getBoundingBox()) && wreck.getY() < FLOOR + 1,
                    "the Hauler left the room, at %s, the tug at %s",
                    wreck.position(),
                    tug.position());
            if (tick == (int) (toHeld / SPEED) + NARROW_WAIT - 5) {
                expect(helper, PodTowing.towed(tug).contains(wreck), "the cable does not reach the Hauler any more");
                long told = toldStuck(pilot);
                expect(helper, told == 2, "the pilot was told %s times in %s ticks", told, NARROW_WAIT);
                expect(helper, chimes(pilot) == 1, "the pilot heard %s chimes", chimes(pilot));
                stuckAt[0] = wreck.getX();
            }
            farthest[0] = Math.max(farthest[0], wreck.getX());
            if (arrived) {
                expect(
                        helper,
                        farthest[0] > stuckAt[0] + 5,
                        "the Hauler did not follow the tug back along the room from %s, it came to %s",
                        stuckAt[0],
                        farthest[0]);
                expect(helper, chimes(pilot) == 2, "stuck twice, the pilot heard %s chimes", chimes(pilot));
                expect(helper, toldStuck(pilot) == 3, "stuck twice, the pilot was told %s times", toldStuck(pilot));
                pilot.leave();
                helper.succeed();
            }
        });
    }

    /**
     * A Hauler hooked round the end of a wall, in a hall that is wide enough for it: the tug flies off along
     * its side of the wall, where the Hauler has no room beside the path at first, and the Hauler is dragged
     * along the other side and comes round the end, through no wall. The pilot is not told that it is stuck.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowHookedAcrossACornerIsDraggedRoundIt(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int wall = X + 8;
        double close = Chassis.TUG.width() / 2.0 + 0.02;
        Vec3 start = new Vec3(wall + 2 + close, FLOOR, CORNER_Z + 3);
        Vec3 lies = new Vec3(wall - 2, FLOOR, CORNER_Z + 3.5);
        MockPlayer pilot = MockPlayers.join(helper, "corner-pilot");
        PodEntity[] pods = {null, null};
        List<BlockPos> chunks = List.of(
                BlockPos.containing(start),
                BlockPos.containing(lies).north(2),
                BlockPos.containing(lies).south(14),
                BlockPos.containing(start).south(14),
                BlockPos.containing(start).east(12),
                BlockPos.containing(start).east(12).south(14));
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            RoomCarver.carve(level, X, X + 24, FLOOR - 1, FLOOR + 6, CORNER_Z, CORNER_Z + 20, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + 23, FLOOR, FLOOR + 5, CORNER_Z + 1, CORNER_Z + 19, Blocks.AIR);
            RoomCarver.carve(
                    level, wall, wall + 1, FLOOR, FLOOR + 5, CORNER_Z + 1, CORNER_Z + 9, LayerBlocks.PACKED_SHALE);
            hookAWreck(helper, level, pods, start, lies, pilot);
        });
        int[] age = {0};
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            PodEntity wreck = pods[1];
            if (tug == null) {
                return;
            }
            Vec3 end = start.add(0, 0, 14);
            boolean arrived = flyAlong(tug, List.of(start, end, end.add(11, 0, 0)), ++age[0] * SPEED);
            expect(helper, level.noBlockCollision(wreck, wreck.getBoundingBox()), "in the wall, %s", wreck.position());
            boolean beforeTheEnd = wreck.getBoundingBox().minZ < CORNER_Z + 10;
            expect(
                    helper,
                    !beforeTheEnd || wreck.getX() < wall,
                    "the Hauler came through the wall to %s, the tug at %s",
                    wreck.position(),
                    tug.position());
            expect(helper, toldStuck(pilot) == 0, "the pilot was told of a stuck tow, at %s", wreck.position());
            if (arrived) {
                expect(helper, wreck.getX() > wall + 2, "the Hauler did not come round, it is at %s", wreck.position());
                pilot.leave();
                helper.succeed();
            }
        });
    }

    /**
     * A tug flies slowly off behind a flat wall, at 30 degrees to straight away from it, in a hall too low for its
     * tow. The Hauler is dragged along the wall and never lies still, yet comes no nearer: the pilot is told, well
     * before the cable is out.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTowThatCreepsAlongAWallIsStuckAndThePilotIsTold(GameTestHelper helper) {
        MockPlayer pilot = MockPlayers.join(helper, "slant-pilot");
        double[] was = {Double.NaN};
        int[] crept = {0};
        behindAWall(helper, SLANT_Z, FLOOR, 2, 0.1, pilot, new Vec3(0.866, 0, 0.5), (tug, wreck) -> {
            crept[0] += wreck.getZ() - was[0] > 0.011 ? 1 : 0;
            was[0] = wreck.getZ();
            double gap = tug.position().distanceTo(wreck.position());
            boolean told = toldStuck(pilot) > 0;
            expect(
                    helper,
                    told || gap < PodTowing.reach() - TowTuning.DEFAULT.reachSpare(),
                    "the pilot was not told of a tow that crept for %s ticks and is %s away",
                    crept[0],
                    gap);
            if (told) {
                expect(helper, crept[0] >= 10, "the tow crept for %s ticks only: this no longer tests it", crept[0]);
            }
            return told;
        });
    }

    /** A Hauler with a row of rock laid into its hull is not dragged on through the row to the open side of it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTowWithARowLaidIntoItIsNotDraggedThroughIt(GameTestHelper helper) {
        MockPlayer pilot = MockPlayers.join(helper, "laid-pilot");
        double[] from = {Double.NaN};
        behindAWall(helper, LAID_Z, FLOOR, 4, 0.1, pilot, new Vec3(1, 0, 0), (tug, wreck) -> {
            if (Double.isNaN(from[0])) {
                from[0] = wreck.getX();
                int row = Mth.floor(wreck.getX() + 1.5);
                RoomCarver.carve(
                        (ServerLevel) wreck.level(),
                        row,
                        row,
                        FLOOR,
                        FLOOR + 5,
                        LAID_Z + 1,
                        LAID_Z + 19,
                        LayerBlocks.PACKED_SHALE);
            }
            expect(
                    helper,
                    wreck.getX() < from[0] + 0.1,
                    "dragged through the row, from %s to %s",
                    from[0],
                    wreck.getX());
            return tug.position().distanceTo(wreck.position()) > PodTowing.reach();
        });
    }

    /**
     * A Hauler whose tug tears off along the other side of a wall at a block a tick is pulled after it at half a block
     * a tick at most, until the cable is out: a pull, and no large search for a tower far off. Over the tug that flies
     * off slowly, in the same columns.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTowIsPulledAlongAWallAtHalfABlockATickAtMost(GameTestHelper helper) {
        MockPlayer pilot = MockPlayers.join(helper, "fast-pilot");
        @Nullable Vec3[] was = {null};
        double[] fastest = {0};
        behindAWall(helper, SLANT_Z, FLOOR + 20, 2, 1, pilot, new Vec3(0, 0, 1), (tug, wreck) -> {
            Vec3 at = wreck.position();
            double step = was[0] == null ? 0 : at.distanceTo(was[0]);
            was[0] = at;
            fastest[0] = Math.max(fastest[0], step);
            expect(helper, step <= 0.5 + 1e-6, "the Hauler was pulled %s blocks in a tick, to %s", step, at);
            boolean out = tug.position().distanceTo(at) > PodTowing.reach();
            expect(helper, !out || fastest[0] > 0.3, "pulled %s a tick at most: this no longer tests it", fastest[0]);
            return out;
        });
    }

    /** The way a stuck tow needs is said in blocks, and in one block for a tug, the only pod that narrow. */
    @GameTest
    public void theWayAStuckTowNeedsIsSaidForItsOwnHull(GameTestHelper helper) {
        for (Chassis chassis : sizes()) {
            TranslatableContents line =
                    (TranslatableContents) PodTowing.stuckLine(chassis).getContents();
            boolean one = chassis.boreWidth() == 1;
            expect(
                    helper,
                    line.getKey().equals("message.deepcharter.towing.stuck" + (one ? "_one_wide" : ""))
                            && List.of(line.getArgs())
                                    .equals(
                                            one
                                                    ? List.of(chassis.boreHeight())
                                                    : List.of(chassis.boreWidth(), chassis.boreHeight())),
                    "a stuck %s reads %s",
                    chassis.id(),
                    line);
        }
        expect(helper, Chassis.TUG.boreWidth() == 1, "a tug is no longer one wide: this tests the short line on none");
        helper.succeed();
    }

    /** What a test of {@link #behindAWall} looks at after each tick; true ends it as passed. */
    private interface Look {
        boolean at(PodEntity tug, PodEntity wreck);
    }

    /**
     * A tug in a hall 3 high and a Hauler in a high one, with a whole wall 2 thick between them and the
     * Hauler's middle {@code before} blocks from it. The tug flies off {@code toward} at {@code speed} blocks a
     * tick. Two scenes share the columns of a {@code z} if their {@code floor}s are apart.
     */
    private static void behindAWall(
            GameTestHelper helper,
            int z,
            int floor,
            double before,
            double speed,
            MockPlayer pilot,
            Vec3 toward,
            Look look) {
        ServerLevel level = TestLayers.level(helper, 1);
        int wall = X + 8;
        Vec3 start = new Vec3(wall + 3, floor, z + 4);
        Vec3 lies = new Vec3(wall - before, floor, z + 4);
        PodEntity[] pods = {null, null};
        List<BlockPos> chunks = List.of(
                BlockPos.containing(lies),
                BlockPos.containing(start).east(12),
                BlockPos.containing(lies).south(14),
                BlockPos.containing(start).east(12).south(14));
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            RoomCarver.carve(level, X, X + 24, floor - 1, floor + 6, z, z + 20, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, wall - 1, floor, floor + 5, z + 1, z + 19, Blocks.AIR);
            RoomCarver.carve(level, wall + 2, X + 23, floor, floor + 2, z + 1, z + 19, Blocks.AIR);
            hookAWreck(helper, level, pods, start, lies, pilot);
        });
        int[] age = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null) {
                return;
            }
            boolean arrived = flyAlong(pods[0], List.of(start, start.add(toward.scale(14))), ++age[0] * speed);
            if (look.at(pods[0], pods[1])) {
                pilot.leave();
                helper.succeed();
                return;
            }
            expect(helper, !arrived, "the tug is at the end of its flight");
        });
    }
}
