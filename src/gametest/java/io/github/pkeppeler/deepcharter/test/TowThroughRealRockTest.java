package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2781 with the real drill in the real rock: what a pod dug, a tug brings its wreck home through,
 * and a Badger makes a drift of its own high enough for a Hauler by driving it once more a row lower.
 */
public class TowThroughRealRockTest {
    private static final int X = 17600;
    private static final int Z = 20000;
    /** Blocks between two digs. */
    private static final int STEP = 64;

    private static final int LAYERS = 5;
    /** Ticks a leg takes at most: a stock drill's slab takes up to 30 seconds in the deep. */
    private static final int LEG_TICKS = 5000;
    /** Ticks a pod's drill does nothing before the rock ahead counts as refused. */
    private static final int REFUSED_TICKS = 60;

    private static final double SPEED = 0.35;
    /** Where the drift is cut in layer 1. */
    private static final int DRIFT_X = 17600;

    private static final int DRIFT_Z = 19900;
    private static final int DRIFT_FLOOR = TestLayers.worldY(1, 60);
    private static final int DRIFT = 20;
    /** Seconds the second pass through the drift may take. */
    private static final double SECOND_PASS_MOST = 60;

    /** A leg of a dig: a direction and how many blocks of it. */
    private record Leg(Direction way, int blocks) {}

    private static final List<Leg> SHAFT_WITH_TWO_BENDS = List.of(
            new Leg(Direction.DOWN, 12),
            new Leg(Direction.EAST, 9),
            new Leg(Direction.DOWN, 10),
            new Leg(Direction.SOUTH, 9),
            new Leg(Direction.DOWN, 5));

    /** A pod digging its legs with its pilot's keys, and the way it went. */
    private static final class Dig {
        final PodEntity pod;
        final MockPlayer pilot;
        final List<Leg> legs;
        final List<Vec3> way = new ArrayList<>();
        private int leg;
        private double from = Double.NaN;
        private int still;
        private Vec3 was = Vec3.ZERO;
        int refused;
        /** Legs left unfinished after {@link #LEG_TICKS}. */
        int cut;

        private int legTicks;

        Dig(PodEntity pod, MockPlayer pilot, List<Leg> legs) {
            this.pod = pod;
            this.pilot = pilot;
            // Lava and the fall into a cave are not what is measured.
            pilot.player().getAbilities().invulnerable = true;
            this.legs = legs;
        }

        boolean done() {
            return leg == legs.size();
        }

        /** Holds the keys of the leg; one that the rock refuses for a minute is left. */
        void tick() {
            Vec3 at = pod.position();
            if (way.isEmpty() || way.getLast().distanceTo(at) > 0.05) {
                way.add(at);
            }
            pod.setFuel(100f);
            pod.setHull(pod.maxHull());
            Leg now = legs.get(leg);
            double along =
                    at.get(now.way.getAxis()) * now.way.getAxisDirection().getStep();
            if (Double.isNaN(from)) {
                from = along;
            }
            still = at.distanceTo(was) < 1e-3 && !pod.drilling() ? still + 1 : 0;
            was = at;
            if (still > REFUSED_TICKS) {
                blast(now.way);
                still = 0;
                refused++;
            }
            if ((along - from >= now.blocks && pod.onGround()) || ++legTicks > LEG_TICKS) {
                cut += legTicks > LEG_TICKS ? 1 : 0;
                legTicks = 0;
                leg++;
                from = Double.NaN;
                pilot.setInput(Input.EMPTY);
                return;
            }
            if (now.way.getAxis().isHorizontal()) {
                pod.setYRot(now.way.toYRot());
            }
            pilot.setInput(now.way == Direction.DOWN ? Inputs.SPRINT : Inputs.FORWARD);
        }

        /** Takes the next slab out where a stock drill does not bite (Company rock), as a charge does. */
        private void blast(Direction way) {
            int wide = pod.chassis().boreWidth();
            BlockPos low = BlockPos.containing(
                    pod.getX() - wide / 2.0 + 0.01, pod.getY() + 0.01, pod.getZ() - wide / 2.0 + 0.01);
            BlockPos high = low.offset(wide - 1, pod.chassis().boreHeight() - 1, wide - 1);
            for (BlockPos cell : BlockPos.betweenClosed(
                    low.relative(way), way == Direction.DOWN ? high.atY(low.getY() - 1) : high.relative(way))) {
                pod.level().setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** One pod's dig in one layer, and then the tug's three flights home: down the middle and in two corners. */
    private static final class Trip {
        final int layer;
        final Chassis chassis;
        final ServerLevel level;
        final Vec3 start;
        final List<String> results = new ArrayList<>();
        private @Nullable Dig dig;
        private List<Vec3> home = List.of();
        private int flight = -1;
        private double flown;
        private double longest;
        private @Nullable PodEntity tug;
        private @Nullable PodEntity wreck;
        private Vec3 was = Vec3.ZERO;

        Trip(ServerLevel level, int layer, Chassis chassis, int index) {
            this.level = level;
            this.layer = layer;
            this.chassis = chassis;
            LayerChain.Band band = TestLayers.band(level, layer);
            start = new Vec3(X + STEP * index, band.minY() + band.height() * 6 / 10, Z + STEP * layer);
        }

        List<BlockPos> chunks() {
            BlockPos at = BlockPos.containing(start);
            List<BlockPos> all = new ArrayList<>();
            for (int dx = -16; dx <= 32; dx += 16) {
                for (int dz = -16; dz <= 32; dz += 16) {
                    all.add(at.offset(dx, 0, dz));
                }
            }
            return all;
        }

        void begin(MockPlayer pilot) {
            BlockPos at = BlockPos.containing(start);
            RoomCarver.carve(level, at.offset(-4, 0, -4), at.offset(4, 24, 4), Blocks.AIR.defaultBlockState());
            PodEntity pod = spawn(level, chassis, start);
            board(pilot, pod);
            dig = new Dig(pod, pilot, SHAFT_WITH_TWO_BENDS);
        }

        boolean done() {
            return flight == 3;
        }

        void tick() {
            Dig digging = dig;
            if (digging == null || done()) {
                return;
            }
            if (!digging.done()) {
                digging.tick();
                if (digging.done()) {
                    digging.pilot.leave();
                    home = new ArrayList<>(digging.way);
                    Collections.reverse(home);
                    digging.pod.discard();
                    flight = 0;
                }
                return;
            }
            if (tug == null) {
                double aside = flight == 0 ? 0 : (chassis.width() - Chassis.TUG.width()) / 2.0 - 0.02;
                double sign = flight == 1 ? 1 : -1;
                offset = new Vec3(aside * sign, 0, aside * sign);
                PodEntity lies = spawn(level, chassis, home.getFirst());
                lies.damageHull(lies.maxHull());
                flown = 5;
                PodEntity towing = spawn(level, Chassis.TUG, along(flown));
                PodTowing.attach(towing, lies);
                tug = towing;
                wreck = lies;
                was = lies.position();
                longest = 0;
                return;
            }
            PodEntity towing = tug;
            PodEntity towed = wreck;
            if (towed == null) {
                return;
            }
            longest = Math.max(longest, towed.position().distanceTo(was));
            was = towed.position();
            flown += SPEED;
            towing.setPos(along(flown));
            towing.setDeltaMovement(Vec3.ZERO);
            double gap = towing.position().distanceTo(towed.position());
            double rope = TowTuning.DEFAULT.trailDistance(towing, towed);
            boolean rock = !level.noBlockCollision(towed, towed.getBoundingBox());
            boolean lost = !PodTowing.towed(towing).contains(towed);
            boolean arrived = flown > length() + 25;
            if (lost || rock || arrived) {
                boolean fine = !lost && !rock && gap <= rope + chassis.width() / 2;
                results.add(String.format(
                        Locale.ROOT,
                        "%s, longest step %.2f%s",
                        fine ? "home" : lost ? "LOST" : rock ? "IN ROCK" : "BEHIND",
                        longest,
                        fine
                                ? ""
                                : String.format(
                                        Locale.ROOT, ", at %s, the tug at %s", towed.position(), towing.position())));
                towing.discard();
                towed.discard();
                tug = null;
                flight++;
                if (done()) {
                    DeepCharter.LOGGER.info(
                            "[tow-rock] layer {} {}: dug {} blocks, {} slabs blasted, {} legs cut short: {}",
                            layer,
                            chassis.id(),
                            Math.round(length()),
                            digging.refused,
                            digging.cut,
                            results);
                }
            }
        }

        private Vec3 offset = Vec3.ZERO;

        private double length() {
            double all = 0;
            for (int i = 1; i < home.size(); i++) {
                all += home.get(i).distanceTo(home.get(i - 1));
            }
            return all;
        }

        /** The place {@code blocks} along the way home, and on up over the room's floor. */
        private Vec3 along(double blocks) {
            double left = blocks;
            for (int i = 1; i < home.size(); i++) {
                Vec3 leg = home.get(i).subtract(home.get(i - 1));
                if (left <= leg.length()) {
                    return home.get(i - 1).add(leg.scale(left / leg.length())).add(offset);
                }
                left -= leg.length();
            }
            return home.getLast().add(offset).add(0, Math.min(18, left), 0);
        }
    }

    /**
     * Every pod digs a shaft with two bends in the rock of each layer, through whatever cave lies there, and is wrecked
     * at its foot; a tug on a cable brings it up the way it dug, in the middle and in two corners of the bore.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 60000)
    public void aTugBringsEveryWreckHomeByTheWayItDug(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<Trip> trips = new ArrayList<>();
        List<Chassis> pods = List.of(Chassis.MOLE, Chassis.PROSPECTOR, Chassis.BADGER, Chassis.HAULER);
        for (int layer = 1; layer <= LAYERS; layer++) {
            for (int i = 0; i < pods.size(); i++) {
                trips.add(new Trip(level, layer, pods.get(i), i));
            }
        }
        for (int i = 0; i < trips.size(); i++) {
            Trip trip = trips.get(i);
            MockPlayer pilot = MockPlayers.join(helper, "rock-" + i);
            List<BlockPos> chunks = trip.chunks();
            int[] ready = {0};
            FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
                if (++ready[0] == chunks.size()) {
                    trip.begin(pilot);
                }
            });
        }
        TestTicks.each(helper, () -> {
            trips.forEach(Trip::tick);
            if (!trips.stream().allMatch(Trip::done)) {
                return;
            }
            List<String> lost = new ArrayList<>();
            for (Trip trip : trips) {
                trip.results.stream()
                        .filter(result -> !result.startsWith("home"))
                        .forEach(result -> lost.add("layer " + trip.layer + " " + trip.chassis.id() + ": " + result));
            }
            expect(helper, lost.isEmpty(), "%s wrecks did not come home: %s", lost.size(), lost);
            helper.succeed();
        });
    }

    /**
     * A Badger's drift is a row too low for a Hauler. Its pilot sinks one slab before the wreck and drives the drift
     * again a row lower, in under a minute for 20 blocks, comes back, hooks the wreck and brings it along the drift
     * and up the shaft, with the keys of a pilot and the real drill.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 4000)
    public void aBadgerDrivesItsDriftARowLowerAndBringsAHaulerHome(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int x = DRIFT_X;
        int z = DRIFT_Z;
        int floor = DRIFT_FLOOR;
        int end = x + 13 + DRIFT;
        Vec3 lies = new Vec3(x + 4, floor, z + 4);
        MockPlayer pilot = MockPlayers.join(helper, "second-pass");
        PodEntity[] pods = {null, null};
        Dig[] dig = {null};
        List<BlockPos> chunks = new ArrayList<>();
        for (int at = x; at <= x + 48; at += 16) {
            chunks.add(new BlockPos(at, floor, z));
        }
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            RoomCarver.carve(level, x, end + 4, floor - 6, floor + 16, z, z + 8, Blocks.STONE);
            RoomCarver.carve(level, x, end + 4, floor + 17, floor + 34, z, z + 8, Blocks.AIR);
            RoomCarver.carve(level, x + 2, x + 12, floor, floor + 5, z + 2, z + 5, Blocks.AIR);
            RoomCarver.carve(level, x + 13, end, floor, floor + 2, z + 2, z + 5, Blocks.AIR);
            RoomCarver.carve(level, end - 3, end, floor, floor + 16, z + 2, z + 5, Blocks.AIR);
            pods[1] = spawn(level, Chassis.HAULER, lies);
            pods[1].damageHull(pods[1].maxHull());
            pods[0] = spawn(level, Chassis.BADGER, lies.add(4, 0, 0));
            for (PodEntity pod : pods) {
                TestCleanups.onFinish(helper, pod::discard);
            }
            board(pilot, pods[0]);
            dig[0] = new Dig(
                    pods[0], pilot, List.of(new Leg(Direction.DOWN, 1), new Leg(Direction.EAST, end - 1 - (x + 8))));
        });
        int[] age = {0};
        int[] stage = {0};
        int[] in = {0};
        TestTicks.each(helper, () -> {
            Dig digging = dig[0];
            if (digging == null) {
                return;
            }
            PodEntity badger = pods[0];
            PodEntity wreck = pods[1];
            age[0]++;
            in[0]++;
            if (in[0] > 2000) {
                throw failure(helper, "stage %s stands, the Badger at %s", stage[0], badger.position());
            }
            badger.setFuel(100f);
            int was = stage[0];
            switch (stage[0]) {
                case 0 -> {
                    digging.tick();
                    if (digging.done()) {
                        double seconds = age[0] / 20.0;
                        DeepCharter.LOGGER.info("[tow-rock] the second pass of {} blocks took {} s", DRIFT, seconds);
                        expect(helper, seconds <= SECOND_PASS_MOST, "the second pass took %s s", seconds);
                        stage[0]++;
                    }
                }
                case 1 -> {
                    // Back to the wreck, and hooked.
                    badger.setYRot(Direction.WEST.toYRot());
                    pilot.setInput(Inputs.FORWARD);
                    if (badger.getX() < x + 9) {
                        pilot.setInput(Input.EMPTY);
                        PodTowing.attach(badger, wreck);
                        stage[0]++;
                    }
                }
                case 2 -> {
                    badger.setYRot(Direction.EAST.toYRot());
                    pilot.setInput(Inputs.FORWARD);
                    if (badger.horizontalCollision && badger.getX() > end - 2) {
                        stage[0]++;
                    }
                }
                case 3 -> {
                    pilot.setInput(Inputs.JUMP);
                    if (badger.getY() > floor + 28) {
                        expect(
                                helper,
                                wreck.getY() > floor + 16
                                        && PodTowing.towed(badger).contains(wreck),
                                "the wreck is not out of the shaft, it is at %s",
                                wreck.position());
                        pilot.leave();
                        helper.succeed();
                    }
                }
                default -> throw new IllegalStateException("stage " + stage[0]);
            }
            in[0] = stage[0] == was ? in[0] : 0;
            expect(
                    helper,
                    level.noBlockCollision(wreck, wreck.getBoundingBox()),
                    "the wreck is in the rock at %s",
                    wreck.position());
        });
    }

    private static PodEntity spawn(ServerLevel level, Chassis chassis, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    // seats-pod: puts the pilot in the pod it digs with
    private static void board(MockPlayer pilot, PodEntity pod) {
        pilot.teleportTo((ServerLevel) pod.level(), pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw new IllegalStateException("the pilot could not board " + pod);
        }
    }
}
