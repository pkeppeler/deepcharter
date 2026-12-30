package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.BeatJar;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the beat of layer 7 (#2813, ADR 0339): a drill that turns in bone on it jars the hull once a
 * beat, one that rests pays nothing and keeps its slab, and a better brace takes most of a jar. The flights drive the
 * real pod down {@value #SLABS} slabs of bone and print what each took, as {@code [beat]} lines.
 */
public class BeatTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(BeatTest.class);
    private static final int LAYER = 7;
    private static final int X = 40_000;
    private static final int Z = 40_000;
    private static final int STEP = 32;
    private static final int ROOM = 5;
    private static final int SLABS = 36;
    private static final int DRILL = 4;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6_000;

    /** What the pods here have told of the beats they met, jarred and kept, as the play log hears it. */
    private static final Map<PodEntity, int[]> TOLD = new WeakHashMap<>();

    static {
        PodEvents.BEAT_MET.register((pod, jarred) -> TOLD.computeIfAbsent(pod, any -> new int[2])[jarred ? 0 : 1]++);
    }

    /** How a pilot takes the beat. */
    private enum Pilot {
        /** Holds the drill down throughout. */
        DIGS_THROUGH,
        /** Lets go a moment before each beat and drills on a moment after it. */
        KEEPS_TIME,
        /** Is late by all that a stroke forgives, and pays nothing. */
        LATE,
        /** Is a tick later than that. */
        TOO_LATE,
        /** Keeps time, but is asleep at one beat in four. */
        MISSES_ONE_IN_FOUR;

        boolean drills(Beat beat) {
            boolean rests = beat.until() <= 5 || beat.since() <= BeatTuning.DEFAULT.stroke() + 3;
            long next = beat.until() <= 5 ? beat.number() + 1 : beat.number();
            int forgiven = BeatTuning.DEFAULT.forgiven();
            return switch (this) {
                // What is pressed now turns the drill in the next tick.
                case LATE -> beat.since() < forgiven - 1 || !beat.strikes();
                case TOO_LATE -> beat.since() < forgiven || !beat.strikes();
                case DIGS_THROUGH -> true;
                case KEEPS_TIME -> !rests;
                case MISSES_ONE_IN_FOUR -> !rests || next % 4 == 0;
            };
        }
    }

    private record Flight(int zone, int brace, Pilot pilot) {}

    /** One flight as it goes. */
    private static final class Going {
        private final Flight flight;
        private final BlockPos feet;
        private final MockPlayer pilot;
        private final PodEntity pod;
        private int ticks;
        private int beats;
        private int jars;
        private float lost;
        private float hull;
        private int[] told = new int[2];
        private boolean finished;

        private Going(Flight flight, BlockPos feet, MockPlayer pilot, PodEntity pod) {
            this.flight = flight;
            this.feet = feet;
            this.pilot = pilot;
            this.pod = pod;
            this.hull = pod.hull();
        }

        private boolean done() {
            return pod.getY() <= feet.getY() - SLABS;
        }

        private void tick(ServerLevel level) {
            pod.setFuel(100f);
            if (pod.hull() < hull) {
                jars++;
                lost += hull - pod.hull();
                pod.setHull(pod.maxHull());
            }
            hull = pod.hull();
            Beat beat = Beat.at(level, pod.getBlockY()).orElseThrow();
            beats += beat.since() == 0 ? 1 : 0;
            pilot.setInput(flight.pilot().drills(beat) ? Inputs.SPRINT : Input.EMPTY);
            ticks++;
        }

        /** Lets go for good: the pod waits for the slower ones, and what it met till now counts. */
        private void finish() {
            finished = true;
            pilot.setInput(Input.EMPTY);
            told = TOLD.getOrDefault(pod, new int[2]).clone();
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotInTheRibVaultsDigsBetweenTheBeats(GameTestHelper helper) {
        fly(helper, 0, 0);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotOnTheFloorOfBonesDigsBetweenTheBeats(GameTestHelper helper) {
        fly(helper, 3, 10);
    }

    private static void fly(GameTestHelper helper, int zone, int room) {
        List<Flight> flights = new ArrayList<>();
        for (Pilot pilot : Pilot.values()) {
            flights.add(new Flight(zone, 0, pilot));
        }
        flights.add(new Flight(zone, 1, Pilot.DIGS_THROUGH));
        flights.add(new Flight(zone, 2, Pilot.DIGS_THROUGH));
        flights.add(new Flight(zone, 3, Pilot.DIGS_THROUGH));
        ServerLevel level = TestLayers.level(helper, LAYER);
        Zones.Span rows = Zones.span(4, CampaignBands.LAYER_7.minY(), CampaignBands.LAYER_7.height(), zone);
        List<BlockPos> feet = new ArrayList<>();
        for (int i = 0; i < flights.size(); i++) {
            feet.add(new BlockPos(X + (room + i) * STEP, rows.high() - 12, Z));
        }
        List<Going> going = new ArrayList<>();
        FarChunks.awaitEntityTicking(helper, level, feet, index -> {
            BlockPos at = feet.get(index);
            Flight flight = flights.get(index);
            BlockState bone = LayerBlocks.PHOSPHORITE.defaultBlockState();
            RoomCarver.carve(level, at.offset(-ROOM, -SLABS - 3, -ROOM), at.offset(ROOM, -1, ROOM), bone);
            RoomCarver.carve(
                    level, at.offset(-ROOM, 0, -ROOM), at.offset(ROOM, 6, ROOM), Blocks.AIR.defaultBlockState());
            MockPlayer pilot = MockPlayers.join(helper, "beat-" + zone + "-" + index);
            pilot.teleportTo(level, Vec3.atBottomCenterOf(at), 0f, 0f);
            pilot.player().setPermanentlyInvulnerable(true);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, level);
            pod.setPos(Vec3.atLowerCornerOf(at));
            ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.DRILL, DRILL);
            ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.HULL, 5);
            if (flight.brace() > 0) {
                ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.BRACE, flight.brace());
            }
            pod.setHull(pod.maxHull());
            level.addFreshEntity(pod);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            going.add(new Going(flight, at, pilot, pod));
        });
        TestTicks.each(helper, () -> {
            if (going.size() < flights.size()) {
                return;
            }
            for (Going each : going) {
                if (!each.finished) {
                    each.tick(level);
                    if (each.done()) {
                        each.finish();
                    }
                }
            }
            if (going.stream().allMatch(each -> each.finished)) {
                judge(helper, going);
                going.forEach(each -> each.pod.discard());
                helper.succeed();
            }
        });
    }

    private static void judge(GameTestHelper helper, List<Going> going) {
        int through = 0;
        for (Going each : going) {
            Flight flight = each.flight;
            int[] told = each.told;
            LOGGER.info(String.format(
                    Locale.ROOT,
                    "[beat] zone %d, brace %d, %s: %d slabs in %.1f s, %d beats, %d jars, %d kept, %.0f of %.0f hull",
                    flight.zone(),
                    flight.brace(),
                    flight.pilot(),
                    SLABS,
                    each.ticks / 20.0,
                    each.beats,
                    each.jars,
                    told[1],
                    each.lost,
                    each.pod.maxHull()));
            expect(helper, told[0] == each.jars, "%s jars, and the log heard of %s", each.jars, told[0]);
            // One that falls as the pod drops to its next slab is neither.
            expect(helper, told[0] + told[1] <= each.beats + 1, "%s beats, %s kept", each.beats, told[1]);
            expect(
                    helper,
                    Math.abs(each.lost - each.jars * BeatJar.cost(each.pod)) < 1,
                    "%s jars took %s hull",
                    each.jars,
                    each.lost);
            if (flight.pilot() == Pilot.DIGS_THROUGH) {
                // The first or the last beat may fall on a pod that is not in bone yet, or no more.
                expect(
                        helper,
                        Math.abs(each.jars - each.beats) <= 1,
                        "a drill held down was jarred %s times in %s beats",
                        each.jars,
                        each.beats);
                through = flight.brace() == 0 ? each.ticks : through;
            }
            if (flight.pilot() == Pilot.LATE) {
                expect(helper, each.jars == 0, "a pilot who is late by what a stroke forgives is jarred %s", each.jars);
            }
            if (flight.pilot() == Pilot.TOO_LATE) {
                expect(helper, each.jars > 0, "a pilot who is a tick later than a stroke forgives is never jarred");
            }
            if (flight.pilot() == Pilot.KEEPS_TIME) {
                expect(helper, each.jars == 0, "a pilot who lets go is jarred %s times", each.jars);
                expect(helper, told[1] * 2 > each.beats, "%s beats, and only %s kept", each.beats, told[1]);
                // What a rest costs is the rest, and not the slab.
                int rests = each.beats * (BeatTuning.DEFAULT.stroke() + 10);
                expect(
                        helper,
                        each.ticks <= through + rests + 60,
                        "keeping time took %s ticks, digging through %s, with %s beats",
                        each.ticks,
                        through,
                        each.beats);
            }
        }
    }
}
