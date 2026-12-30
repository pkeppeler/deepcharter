package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.UndertowTest.LOGGER;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.LONGEST;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.TUNING;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.blast;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.does;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.times;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.timesTold;
import static io.github.pkeppeler.deepcharter.test.UndertowTest.told;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.UndertowPool;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;

/**
 * The Undertow's hunt (#927), in {@link UndertowTest}'s halls and through its helpers: which pod it turns to when it
 * has hunted one in vain, and what it does with every pod out of its reach.
 */
public class UndertowHuntTest {
    /** By then all of it has followed its head to the first pod, wherever on its circle it began. */
    private static final int COMES_BY = TUNING.stirTicks() + 2 * TUNING.circleTicks();

    /** How far down the middle of a pod's own bore it stays. */
    private static final int DOWN_BORE = UndertowPool.BED - 1;

    /** The most ticks until it pulls at a pod in the open: a circle, a look all round, and the silt. */
    private static final int PULLED_BY = 950;

    /** Ticks after which the water of a new hall has settled: until then it would run into a hole in the floor. */
    private static final int SETTLED_TICKS = 40;

    /**
     * A pod can always go down: a stock Mole's bore shelters it, at no cost in hull, from a draw that takes a pod in
     * the open beside it to the coil.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBoreSheltersAStockMoleAllTheWayDown(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        PodEntity[] open = {null};
        float[] hull = {0};
        boolean[] took = {false};
        UndertowPool.start(
                helper,
                11,
                pool -> {
                    pilot[0] = pool.person("UndertowCrosser", 0, 0);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot[0]);
                    hull[0] = pod[0].hull();
                    open[0] = pool.pod(PodRegistry.POD, 6.5, 0.5, pool.person("UndertowOpen", 6, 0));
                    pool.wake();
                    pilot[0].setInput(Inputs.SPRINT);
                },
                pool -> {
                    int down = pool.floor().getY() - pod[0].getBlockY();
                    expect(
                            helper,
                            pool.ticks() < LONGEST,
                            "the Mole is %s rows down, and the pod in the open was coiled: %s",
                            down,
                            took[0]);
                    expect(helper, does(pod[0]) != Does.PULLS && does(pod[0]) != Does.COILS, "the bore shelters it");
                    took[0] |= does(open[0]) == Does.COILS;
                    if (down >= UndertowPool.BED - 1) {
                        pilot[0].releaseInput();
                    }
                    if (took[0] && down >= UndertowPool.BED - 1) {
                        LOGGER.info("[undertow] a stock Mole is {} rows down in {} ticks", down, pool.ticks());
                        expect(helper, pod[0].hull() >= hull[0], "it costs no hull, %s is left", pod[0].hull());
                        pool.succeed();
                    }
                });
    }

    /**
     * A pod down its bore is no shelter for one that comes by in the open (#2661): the Undertow swims round the first,
     * under the floor there, and still lies down where it has open water to the other.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodInTheOpenIsDrawnWhileItSwimsRoundOneDeepInItsBore(GameTestHelper helper) {
        PodEntity[] pod = {null, null};
        int deep = UndertowPool.BED - 1;
        // By then all of it has followed its head under the floor, wherever on its circle it began.
        int comesBy = TUNING.stirTicks() + 2 * TUNING.circleTicks();
        UndertowPool.start(
                helper,
                27,
                pool -> {
                    pool.bore(deep);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pool.person("UndertowDeep", 0, 0));
                    pod[0].setPos(pod[0].position().add(0, -deep, 0));
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the pod in the open should be coiled by now");
                    Does does = does(pod[0]);
                    expect(
                            helper,
                            does != Does.PULLS && does != Does.COILS,
                            "the bore shelters the other, it %s",
                            does);
                    if (pool.ticks() == comesBy) {
                        pod[1] = pool.pod(PodRegistry.POD, 6.5, 0.5, pool.person("UndertowBeside", 6, 0));
                    }
                    if (pod[1] != null && does(pod[1]) == Does.COILS) {
                        pool.succeed();
                    }
                });
    }

    /**
     * A pod far down a tunnel in the wall, round its bend, is no shelter for one in the open (#2671). Though its drill
     * would call the Undertow first, it stays given up after the first draw on the other.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodDeepInASideTunnelForOneInTheOpen(GameTestHelper helper) {
        int face = -20;
        givesUp(
                helper,
                26,
                "Bend",
                pool -> {
                    pool.pillar(-UndertowPool.HALF, -UndertowPool.HALF, 5, UndertowPool.HALF);
                    pool.water(face + 1, 0, -1, 5, 2, 1);
                    pool.water(face + 1, 0, -1, face + 3, 2, 7);
                },
                new Vec3(face + 2.5, 0, 6.5),
                new Vec3(14.5, 0, 12.5),
                2,
                (pool, pilot, pod) -> {
                    drillWest(helper, pool, pilot, pod, face);
                    expect(helper, !told(pilot, "undertow_turns"), "it never turns to a pod in rock");
                });
    }

    /** Nor is one in rock over it, such as in a tunnel high in the wall: the circle is then over the open water. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodInRockForOneInTheOpenBelowIt(GameTestHelper helper) {
        givesUp(
                helper,
                28,
                "Over",
                pool -> {
                    pool.rock(
                            -UndertowPool.HALF,
                            6,
                            -UndertowPool.HALF,
                            UndertowPool.HALF,
                            UndertowPool.HEIGHT,
                            UndertowPool.HALF);
                    pool.water(-1, 6, -1, 1, 11, 1);
                    pool.water(-1, 9, -1, 6, 11, 1);
                },
                new Vec3(5.5, 9, 0.5),
                new Vec3(-5.5, 0, 0.5));
    }

    /** Nor is one in its bore in a pocket of water of its own: from there no part of the body sees the other pocket. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodInAnotherPocketForOneInTheOpen(GameTestHelper helper) {
        givesUp(
                helper,
                34,
                "Pocket",
                pool -> {
                    pool.pillar(9, -UndertowPool.HALF, 13, UndertowPool.HALF);
                    pool.water(-13, -DOWN_BORE, -1, -11, -1, 1);
                },
                new Vec3(-11.5, -DOWN_BORE, 0.5),
                new Vec3(20.5, 0, 0.5));
    }

    private static void givesUp(
            GameTestHelper helper, int index, String name, Consumer<UndertowPool> dig, Vec3 hidden, Vec3 open) {
        givesUp(helper, index, name, dig, hidden, open, 1, (pool, pilot, pod) -> {
            Does does = does(pod);
            expect(helper, does != Does.PULLS && does != Does.COILS, "rock shelters the first pod, it %s", does);
            expect(helper, !told(pilot, "undertow_turns"), "it never turns to a pod in rock");
        });
    }

    /** What the first pod does each tick, and what has to hold for it. */
    private interface First {
        void tick(UndertowPool pool, MockPlayer pilot, PodEntity pod);
    }

    /**
     * One pod is {@code hidden} and another comes by in the {@code open}. The Undertow gives the first up, warns the
     * second, circles as long as before any draw, and coils it {@code coils} times.
     */
    private static void givesUp(
            GameTestHelper helper,
            int index,
            String name,
            Consumer<UndertowPool> dig,
            Vec3 hidden,
            Vec3 open,
            int coils,
            First first) {
        PodEntity[] pod = {null, null};
        MockPlayer[] pilot = {null, null};
        int[] turnedAt = {-1};
        int[] coiled = {0};
        boolean[] held = {false};
        UndertowPool.start(
                helper,
                index,
                pool -> {
                    dig.accept(pool);
                    pilot[0] = pool.person("Undertow" + name + "A", 0, 0);
                    pod[0] = pool.pod(PodRegistry.POD, hidden.x, hidden.z, pilot[0]);
                    pod[0].setPos(pod[0].position().add(0, hidden.y, 0));
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the pod in the open is coiled %s times only", coiled[0]);
                    first.tick(pool, pilot[0], pod[0]);
                    if (pool.ticks() == COMES_BY) {
                        pilot[1] = pool.person("Undertow" + name + "B", 0, 0);
                        pod[1] = pool.pod(PodRegistry.POD, open.x, open.z, pilot[1]);
                    }
                    if (pod[1] == null) {
                        return;
                    }
                    if (turnedAt[0] < 0 && told(pilot[1], "undertow_turns")) {
                        turnedAt[0] = pool.ticks();
                    }
                    Does does = does(pod[1]);
                    if (coiled[0] == 0 && does == Does.DRIFTS) {
                        expect(
                                helper,
                                turnedAt[0] >= 0 && pool.ticks() - turnedAt[0] >= TUNING.circleTicks(),
                                "it says that it turns, and circles before it draws: said at %s, drew at %s",
                                turnedAt[0],
                                pool.ticks());
                    }
                    if (does == Does.COILS && !held[0]) {
                        coiled[0]++;
                    }
                    held[0] = does == Does.COILS;
                    if (held[0]) {
                        pilot[1].setInput(Inputs.SPRINT);
                    } else {
                        pilot[1].releaseInput();
                    }
                    if (coiled[0] == coils) {
                        long times = timesTold(pilot[1], "undertow_turns");
                        // A pod that is out of its reach for good has no turn between.
                        expect(helper, coils == 1 || times == 1, "it stays with the second, turned %s times", times);
                        pool.succeed();
                    }
                });
    }

    /**
     * A drill that bites rock holds its pod, and calls the Undertow first: but one that goes on drilling down a
     * straight tunnel is given up like one behind rock.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodThatOnlyDrillsForOneInTheOpen(GameTestHelper helper) {
        int face = -20;
        givesUp(
                helper,
                29,
                "Drill",
                pool -> {
                    pool.pillar(-UndertowPool.HALF, -UndertowPool.HALF, 5, UndertowPool.HALF);
                    pool.water(face + 1, 0, -1, 5, 2, 1);
                },
                new Vec3(face + 2.5, 0, 0.5),
                new Vec3(14.5, 0, 12.5),
                1,
                (pool, pilot, pod) -> drillWest(helper, pool, pilot, pod, face));
    }

    /** Keeps {@code pod} drilling west at the rock that begins at {@code face}. */
    private static void drillWest(GameTestHelper helper, UndertowPool pool, MockPlayer pilot, PodEntity pod, int face) {
        expect(helper, does(pod) != Does.COILS, "its drill holds the first pod");
        if (pool.ticks() == 1) {
            pod.setYRot(90f);
            pilot.setInput(Inputs.FORWARD);
        }
        // Back from each slab it has bored, with the rock whole again: the hall is not as long as the test.
        if (pod.getX() < pool.at(face, 0).x) {
            pod.setPos(pod.position().add(3, 0, 0));
            int z = pod.getBlockZ() - pool.floor().getZ();
            pool.rock(face - 5, 0, z - 1, face, 2, z + 1);
        }
    }

    /** A drill at a wall in open water is given up too, though the Undertow finds room to lie down and draws at it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodThatDrillsInTheOpen(GameTestHelper helper) {
        int face = -22;
        givesUp(
                helper,
                33,
                "Face",
                pool -> {
                    pool.pillar(-UndertowPool.HALF, -UndertowPool.HALF, face, UndertowPool.HALF);
                    pool.pillar(4, -UndertowPool.HALF, 8, UndertowPool.HALF);
                },
                new Vec3(face + 2.5, 0, 0.5),
                new Vec3(18.5, 0, 0.5),
                1,
                (pool, pilot, pod) -> drillWest(helper, pool, pilot, pod, face));
    }

    /** So is one that slips behind rock at each draw and comes out again as it circles. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itGivesUpAPodThatHidesAtEachDraw(GameTestHelper helper) {
        Vec3 out = new Vec3(-20.5, 0, 0.5);
        Vec3 box = new Vec3(-20, 0, 13);
        givesUp(
                helper,
                32,
                "Duck",
                pool -> {
                    box(pool, box);
                    pool.pillar(4, -UndertowPool.HALF, 8, UndertowPool.HALF);
                },
                out,
                new Vec3(18.5, 0, 0.5),
                1,
                (pool, pilot, pod) -> {
                    expect(helper, does(pod) != Does.COILS, "it hides in time");
                    ducks(pool, pod, out, box);
                });
    }

    /**
     * What it gave up is not safe for good: when the other hides in its turn and the first comes out, it turns back.
     * Who is on foot is told nothing of it: they have no pod to hide.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itTurnsBackToAPodThatComesOut(GameTestHelper helper) {
        PodEntity[] pods = {null, null};
        MockPlayer[] people = {null, null, null};
        int[] turns = {0};
        UndertowPool.start(
                helper,
                31,
                pool -> {
                    twoPockets(pool);
                    for (int i = 0; i < 2; i++) {
                        people[i] = pool.person("UndertowBack" + i, 0, 0);
                        pods[i] = pool.pod(PodRegistry.POD, 0, 0, people[i]);
                    }
                    people[2] = pool.person("UndertowBackFoot", -14, 20);
                    comesOut(pool, pods, 1);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should have turned back by now, turned %s", turns[0]);
                    int open = 1 - turns[0] % 2;
                    Does hidden = does(pods[1 - open]);
                    expect(
                            helper,
                            hidden != Does.PULLS && hidden != Does.COILS,
                            "rock shelters the pod that hides, it %s",
                            hidden);
                    if (does(pods[open]) != Does.PULLS) {
                        return;
                    }
                    turns[0]++;
                    comesOut(pool, pods, 1 - open);
                    if (turns[0] == 3) {
                        expect(helper, told(people[0], "undertow_turns"), "whom it turns back to is told");
                        expect(helper, !told(people[2], "undertow_turns"), "whoever is on foot is not");
                        pool.succeed();
                    }
                });
    }

    /** A wall across the hall, with a pocket on each side of it and a bore in each pocket. */
    private static void twoPockets(UndertowPool pool) {
        pool.pillar(-9, -UndertowPool.HALF, 9, UndertowPool.HALF);
        pool.water(-21, -DOWN_BORE, -1, -19, -1, 1);
        pool.water(19, -DOWN_BORE, -1, 21, -1, 1);
    }

    /** Pod {@code open} is in the open of its own pocket, and the other down the bore of its own. */
    private static void comesOut(UndertowPool pool, PodEntity[] pods, int open) {
        for (int i = 0; i < pods.length; i++) {
            pods[i].setPos(place(pool, i, i == open));
        }
    }

    /** Where pod {@code i} is in its own pocket: in the open, or down its bore. */
    private static Vec3 place(UndertowPool pool, int i, boolean open) {
        double x = i == 0 ? -19.5 : 20.5;
        return open ? pool.at(x, 9.5) : pool.at(x, 0.5).add(0, -DOWN_BORE, 0);
    }

    /** Slips {@code pod} behind rock, in the box round {@code box}, at each draw, and else out to {@code out}. */
    private static void ducks(UndertowPool pool, PodEntity pod, Vec3 out, Vec3 box) {
        Vec3 to = pool.mouth().isPresent() ? box : out;
        pod.setPos(pool.at(to.x, to.z));
    }

    /** A closed box of rock with room for one pod round {@code box}. */
    private static void box(UndertowPool pool, Vec3 box) {
        int x = (int) box.x;
        int z = (int) box.z;
        pool.pillar(x - 4, z - 4, x + 3, z + 3);
        pool.water(x - 2, 0, z - 2, x + 1, 3, z + 1);
    }

    /** One that it gave up and that then comes out has its turn again, though the other is never caught either. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatComesOutIsHuntedWhileTheOtherHidesAtEachDraw(GameTestHelper helper) {
        PodEntity[] pod = {null, null};
        MockPlayer[] pilot = {null, null, null};
        Vec3 box = new Vec3(20, 0, -14);
        UndertowPool.start(
                helper,
                30,
                pool -> {
                    pool.pillar(-9, -UndertowPool.HALF, 9, UndertowPool.HALF);
                    pool.water(-21, -DOWN_BORE, -1, -19, -1, 1);
                    box(pool, box);
                    for (int i = 0; i < 2; i++) {
                        pilot[i] = pool.person("UndertowOut" + i, 0, 0);
                        pod[i] = pool.pod(PodRegistry.POD, 0, 0, pilot[i]);
                    }
                    comesOut(pool, pod, 1);
                    // A third stays in rock, nearer to the first than the second is.
                    pilot[2] = pool.person("UndertowOut2", 0, 0);
                    pool.water(-21, -DOWN_BORE, -11, -19, -1, -9);
                    PodEntity stays = pool.pod(PodRegistry.POD, -19.5, -9.5, pilot[2]);
                    stays.setPos(stays.position().add(0, -DOWN_BORE, 0));
                    pool.wake();
                },
                pool -> {
                    expect(helper, !told(pilot[2], "undertow_turns"), "it never turns to the pod that stays in rock");
                    expect(helper, pool.ticks() < LONGEST, "the pod that came out should be drawn by now");
                    ducks(pool, pod[1], new Vec3(20.5, 0, 9.5), box);
                    if (told(pilot[1], "undertow_turns")
                            && pod[0].getY() < pool.floor().getY()) {
                        pod[0].setPos(pool.at(-19.5, 9.5));
                    }
                    if (does(pod[0]) == Does.PULLS) {
                        pool.succeed();
                    }
                });
    }

    /** Two that hide at each draw do not keep it between them: a third in the open has its turn, and is caught. */
    @GameTest(maxTicks = MAX_TICKS)
    public void twoThatHideAtEachDrawShelterNoThird(GameTestHelper helper) {
        List<PodEntity> pods = new ArrayList<>();
        Vec3[] out = {new Vec3(-19.5, 0, -4.5), new Vec3(-19.5, 0, 5.5)};
        Vec3[] boxes = {new Vec3(-23, 0, -16), new Vec3(-23, 0, 17)};
        UndertowPool.start(
                helper,
                40,
                pool -> {
                    pool.pillar(-4, -UndertowPool.HALF, 9, UndertowPool.HALF);
                    for (Vec3 box : boxes) {
                        box(pool, box);
                    }
                    for (int i = 0; i < boxes.length; i++) {
                        pods.add(pool.pod(PodRegistry.POD, out[i].x, out[i].z, pool.person("UndertowThree" + i, 0, 0)));
                    }
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the third pod should be coiled by now");
                    for (int i = 0; i < boxes.length; i++) {
                        ducks(pool, pods.get(i), out[i], boxes[i]);
                    }
                    // By then it hunts the two.
                    if (pool.ticks() == COMES_BY) {
                        pods.add(pool.pod(PodRegistry.POD, 20.5, 0.5, pool.person("UndertowThree2", 0, 0)));
                    }
                    if (pods.size() == 3 && does(pods.get(2)) == Does.COILS) {
                        pool.succeed();
                    }
                });
    }

    /** A draw that catches nobody is in vain like the circle before it: it turns {@code vainTicks} after it began. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDrawThatCatchesNobodyIsInVainToo(GameTestHelper helper) {
        int[] drew = {0};
        byOneThatDucks(helper, 41, "UndertowVain", (pool, pilots) -> {
            drew[0] += pool.mouth().isPresent() ? 1 : 0;
            int late = TUNING.stirTicks() + TUNING.vainTicks() + 10;
            expect(helper, pool.ticks() < late, "it should have turned by now, it drew for %s ticks", drew[0]);
            if (told(pilots[1], "undertow_turns")) {
                expect(helper, drew[0] > 0, "it drew before it turned");
                pool.succeed();
            }
        });
    }

    /** A blow begins the count anew: it turns to no other pod until it has hunted in vain for as long again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBlowBeginsTheCountInVainAnew(GameTestHelper helper) {
        int[] struck = {-1};
        byOneThatDucks(helper, 42, "UndertowStruck", (pool, pilots) -> {
            if (struck[0] < 0 && pool.mouth().isPresent()) {
                struck[0] = pool.ticks();
                blast(pool, pool.mouth().get());
            }
            expect(helper, pool.ticks() < LONGEST, "it should have turned by now");
            if (told(pilots[1], "undertow_turns")) {
                int since = pool.ticks() - struck[0];
                expect(helper, struck[0] >= 0 && since >= TUNING.vainTicks(), "it turned %s ticks after a blow", since);
                pool.succeed();
            }
        });
    }

    /** While a decoy sounds it hunts no pod, and so turns to none, however long it was in vain before. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itTurnsToNoPodWhileADecoySounds(GameTestHelper helper) {
        Vec3[] decoy = {null};
        boolean[] drew = {false};
        byOneThatDucks(helper, 43, "UndertowNoise", (pool, pilots) -> {
            drew[0] |= pool.mouth().isPresent();
            if (decoy[0] == null && drew[0] && pool.mouth().isEmpty()) {
                decoy[0] = pool.decoy(-14, -14, LONGEST);
            }
            expect(helper, pool.ticks() < LONGEST, "it should lie round the decoy by now");
            for (MockPlayer pilot : pilots) {
                expect(helper, !told(pilot, "undertow_turns"), "it goes to the decoy, and turns to no pod");
            }
            if (decoy[0] != null
                    && pool.mouth().filter(at -> at.distanceTo(decoy[0]) < 3).isPresent()) {
                pool.succeed();
            }
        });
    }

    /** It hunts one that hides at each draw, so each is in vain. {@code each} is given its pilot, then the other's. */
    private static void byOneThatDucks(
            GameTestHelper helper, int index, String name, BiConsumer<UndertowPool, MockPlayer[]> each) {
        Vec3 out = new Vec3(-6.5, 0, 0.5);
        Vec3 box = new Vec3(-7, 0, 10);
        PodEntity[] ducker = {null};
        MockPlayer[] pilots = {null, null};
        UndertowPool.start(
                helper,
                index,
                pool -> {
                    // The other is in a pocket of its own, so that each draw is at the one that hides.
                    pool.pillar(14, -UndertowPool.HALF, 16, UndertowPool.HALF);
                    box(pool, box);
                    for (int i = 0; i < 2; i++) {
                        pilots[i] = pool.person(name + i, 0, 0);
                    }
                    ducker[0] = pool.pod(PodRegistry.POD, out.x, out.z, pilots[0]);
                    pool.pod(PodRegistry.POD, 24.5, 0.5, pilots[1]);
                    pool.wake();
                },
                pool -> {
                    ducks(pool, ducker[0], out, box);
                    each.accept(pool, pilots);
                });
    }

    /** The pods whose drill bites in every tick: a real one lets go between two slabs. */
    private static final Set<UUID> DRILLS = new HashSet<>();

    static {
        PodEvents.AFTER_TICK.register(pod -> {
            if (DRILLS.contains(pod.getUUID())) {
                pod.setDrilling(true);
            }
        });
    }

    /**
     * A pod that its drill holds in open water has no turn when the other hides, as the water could not carry it. Nor
     * is it told that rock hides it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itTurnsToNoPodThatDrillsAndRockDoesNotHideIt(GameTestHelper helper) {
        PodEntity[] pods = {null, null};
        MockPlayer[] pilots = {null, null};
        long[] alone = {0};
        UndertowPool.start(
                helper,
                44,
                pool -> {
                    twoPockets(pool);
                    pilots[0] = pool.person("UndertowBites0", -20, 9);
                    pods[0] = pool.pod(PodRegistry.POD, -19.5, 9.5, pilots[0]);
                    DRILLS.add(pods[0].getUUID());
                    pool.wake();
                },
                pool -> {
                    if (pool.ticks() < COMES_BY) {
                        // As on its own it may be told that it is hidden.
                        alone[0] = timesTold(pilots[0], "undertow_circles");
                        return;
                    }
                    if (pool.ticks() == COMES_BY) {
                        pilots[1] = pool.person("UndertowBites1", 0, 0);
                        pods[1] = pool.pod(PodRegistry.POD, 20.5, 9.5, pilots[1]);
                    }
                    if (told(pilots[1], "undertow_turns")) {
                        pods[1].setPos(place(pool, 1, false));
                    }
                    expect(helper, pool.ticks() < LONGEST, "it should circle the pod in rock by now");
                    expect(helper, !told(pilots[0], "undertow_turns"), "it turns to no pod that drills");
                    expect(
                            helper,
                            timesTold(pilots[0], "undertow_circles") == alone[0],
                            "rock does not hide the pod that drills");
                    if (told(pilots[1], "undertow_circles")) {
                        DRILLS.remove(pods[0].getUUID());
                        pool.succeed();
                    }
                });
    }

    /**
     * It sees the first pod only down a corridor, from places beside a pod boxed in rock, where it never lies down. So
     * that one keeps its turn for one look all round, whatever it draws meanwhile at one that ducks, and no longer. As
     * the pod is in its reach, it is never told that rock hides it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void onePodSeenButNeverDrawnKeepsItsTurnForOneRound(GameTestHelper helper) {
        MockPlayer[] pilot = {null, null};
        PodEntity[] ducker = {null};
        Vec3 boxed = new Vec3(-3, 0, 6);
        Vec3 out = new Vec3(8.5, 0, -19.5);
        Vec3 box = new Vec3(20, 0, -20);
        int[] turnedAt = {-1};
        UndertowPool.start(
                helper,
                36,
                pool -> {
                    pool.pillar(-UndertowPool.HALF, -9, UndertowPool.HALF, UndertowPool.HALF);
                    pool.water(-24, 0, -1, 0, 2, 1);
                    box(pool, boxed);
                    box(pool, box);
                    pool.pod(PodRegistry.POD, boxed.x, boxed.z, pool.person("UndertowSlot0", 0, 0));
                    pilot[0] = pool.person("UndertowSlot1", 0, 0);
                    pool.pod(PodRegistry.POD, -22.5, 0.5, pilot[0]);
                    pool.wake();
                },
                pool -> {
                    if (pool.ticks() == COMES_BY) {
                        pilot[1] = pool.person("UndertowSlot2", 0, 0);
                        ducker[0] = pool.pod(PodRegistry.POD, out.x, out.z, pilot[1]);
                    }
                    expect(helper, !told(pilot[0], "undertow_circles"), "rock does not hide the pod that it sees");
                    if (turnedAt[0] < 0 && told(pilot[0], "undertow_turns")) {
                        turnedAt[0] = pool.ticks();
                    }
                    if (ducker[0] == null) {
                        expect(helper, pool.ticks() < LONGEST, "it should hunt the pod in the corridor");
                        return;
                    }
                    ducks(pool, ducker[0], out, box);
                    int lasted = pool.ticks() - turnedAt[0];
                    expect(helper, turnedAt[0] >= 0 && lasted < 850, "its turn is over by now, after %s ticks", lasted);
                    if (told(pilot[1], "undertow_turns")) {
                        expect(helper, lasted >= 600, "it looks from all round before it turns, not %s ticks", lasted);
                        pool.succeed();
                    }
                });
    }

    /** When the pod that it hunts is left by its crew, the next has a whole turn, not the end of that one's. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theNextPodHasATurnOfItsOwnWhenTheHuntedOneIsLeft(GameTestHelper helper) {
        MockPlayer[] pilot = {null, null, null};
        // Shortly before its next look: it looks every 100 ticks for another pod than the two in rock.
        int left = COMES_BY + 25;
        UndertowPool.start(
                helper,
                39,
                pool -> {
                    pool.pillar(-9, -UndertowPool.HALF, 9, UndertowPool.HALF);
                    for (int i = 0; i < 2; i++) {
                        // The first is the nearer.
                        int z = 10 * i;
                        pool.water(-21, -DOWN_BORE, z - 1, -19, -1, z + 1);
                        pilot[i] = pool.person("UndertowLeft" + i, 0, 0);
                        PodEntity pod = pool.pod(PodRegistry.POD, -19.5, z + 0.5, pilot[i]);
                        pod.setPos(pod.position().add(0, -DOWN_BORE, 0));
                    }
                    pool.wake();
                },
                pool -> {
                    if (pool.ticks() == COMES_BY) {
                        pilot[2] = pool.person("UndertowLeft2", 0, 0);
                        pool.pod(PodRegistry.POD, 20.5, 0.5, pilot[2]);
                    }
                    if (pool.ticks() == left) {
                        pilot[0].player().stopRiding();
                    }
                    if (pilot[2] != null && told(pilot[2], "undertow_turns")) {
                        int lasted = pool.ticks() - left;
                        expect(helper, lasted >= TUNING.vainTicks(), "the next had %s ticks", lasted);
                        pool.succeed();
                    }
                    expect(helper, pool.ticks() < LONGEST, "it should have turned to the pod in the open");
                });
    }

    /**
     * The crew of {@code pod} gets out every ten seconds, first 180 {@code ticks} into it, and in again after half a
     * second.
     */
    private static void comesAndGoes(MockPlayer pilot, PodEntity pod, int ticks) {
        int at = ticks % 200;
        if (at == 180) {
            pilot.player().stopRiding();
        } else if (at == 190) {
            pilot.player().startRiding(pod);
        }
    }

    /** A crew in rock that gets out of its pod and in again gives up its turn: it cannot begin it anew forever. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodInRockWhoseCrewComesAndGoesIsNoShelter(GameTestHelper helper) {
        leftAgainAndAgain(helper, 37, "UndertowBlink", false);
    }

    /** Nor can it when the pod in the open was passed over before: the one that left still comes after it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void onePassedOverBeforeComesAheadOfOneThatIsLeftAgainAndAgain(GameTestHelper helper) {
        leftAgainAndAgain(helper, 38, "UndertowAhead", true);
    }

    /**
     * Pod 0 is in rock, and its crew comes and goes; pod 1 is in the open. With {@code before}, pod 1 was in rock first
     * and was passed over for pod 0.
     */
    private static void leftAgainAndAgain(GameTestHelper helper, int index, String name, boolean before) {
        PodEntity[] pods = {null, null};
        MockPlayer[] pilots = {null, null};
        int first = before ? 1 : 0;
        int[] from = {-1};
        UndertowPool.start(
                helper,
                index,
                pool -> {
                    twoPockets(pool);
                    pilots[first] = pool.person(name + first, first == 0 ? -20 : 20, 9);
                    pods[first] = pool.pod(PodRegistry.POD, 0, 0, pilots[first]);
                    pods[first].setPos(place(pool, first, false));
                    pool.wake();
                },
                pool -> {
                    int second = 1 - first;
                    if (pool.ticks() == COMES_BY) {
                        pilots[second] = pool.person(name + second, 0, 0);
                        pods[second] = pool.pod(PodRegistry.POD, 0, 0, pilots[second]);
                        pods[second].setPos(place(pool, second, true));
                    }
                    if (from[0] < 0) {
                        expect(helper, pool.ticks() < LONGEST, "it should have turned to the first pod");
                        if (pool.ticks() >= COMES_BY && (!before || told(pilots[0], "undertow_turns"))) {
                            from[0] = pool.ticks();
                            comesOut(pool, pods, 1);
                        } else {
                            if (!before) {
                                comesAndGoes(pilots[0], pods[0], pool.ticks());
                            }
                            return;
                        }
                    }
                    comesAndGoes(pilots[0], pods[0], before ? pool.ticks() - from[0] : pool.ticks());
                    int waited = pool.ticks() - from[0];
                    expect(helper, waited < PULLED_BY, "the pod in the open should be pulled by now");
                    if (does(pods[1]) == Does.PULLS) {
                        pool.succeed();
                    }
                });
    }

    /** With every pod in rock there is none to turn to: it swims on, says why, and draws none of them. */
    @GameTest(maxTicks = MAX_TICKS)
    public void withEveryPodInRockItOnlyCircles(GameTestHelper helper) {
        PodEntity[] pods = {null, null};
        MockPlayer[] pilots = {null, null};
        int over = TUNING.stirTicks() + TUNING.circleTicks() + 3 * TUNING.vainTicks();
        UndertowPool.start(
                helper,
                35,
                pool -> {
                    for (int i = 0; i < 2; i++) {
                        int x = i == 0 ? -8 : 8;
                        pool.water(x - 1, -DOWN_BORE, -1, x + 1, -1, 1);
                        pilots[i] = pool.person("UndertowBored" + i, x, 0);
                        pods[i] = pool.pod(PodRegistry.POD, x + 0.5, 0.5, pilots[i]);
                        pods[i].setPos(pods[i].position().add(0, -DOWN_BORE, 0));
                    }
                    pool.wake();
                },
                pool -> {
                    for (PodEntity pod : pods) {
                        Does does = does(pod);
                        expect(helper, does == Does.STIRS || does == Does.NOTHING, "rock shelters both, one %s", does);
                    }
                    if (pool.ticks() == over) {
                        for (MockPlayer pilot : pilots) {
                            expect(helper, told(pilot, "undertow_circles"), "it says why it only circles");
                            expect(helper, !told(pilot, "undertow_turns"), "and that it turns to neither");
                        }
                        pool.succeed();
                    }
                });
    }

    /**
     * A crust that has been opened is a dry hole with the water over it ({@code LayerTuning.crustThickness}): a pod in
     * it is out of its reach while it draws one in the open. So it never holds a crew off the way down.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodInADryHoleOfTheFloorIsOutOfItsReach(GameTestHelper helper) {
        PodEntity[] pod = {null, null};
        Vec3[] still = {null, null};
        UndertowPool.start(
                helper,
                17,
                pool -> {
                    pod[0] = pool.pod(PodRegistry.BADGER, 0.5, 0.5, pool.person("UndertowHole", 0, 0));
                    pod[1] = pool.pod(PodRegistry.POD, 0.5, 9.5, pool.person("UndertowOver", 0, 9));
                    pool.wake();
                    still[1] = pod[1].position();
                },
                pool -> {
                    if (pool.ticks() == SETTLED_TICKS) {
                        // Cut to the last row: its roof still stands in the water, its middle does not.
                        int deep = LayerTuning.DEFAULT.crustThickness() - 1;
                        pool.dryHole(2, deep);
                        pod[0].setPos(pod[0].position().add(0, -deep, 0));
                        still[0] = pod[0].position();
                    }
                    if (still[0] == null) {
                        return;
                    }
                    Does does = does(pod[0]);
                    expect(helper, pool.ticks() < LONGEST, "the pod in the open should be drawn");
                    expect(
                            helper,
                            does == Does.STIRS || does == Does.NOTHING,
                            "a pod in a dry hole feels nothing of it, it %s",
                            does);
                    expect(
                            helper,
                            pod[0].position().distanceTo(still[0]) < 0.01,
                            "a pod in a dry hole stays, it went to %s",
                            pod[0].position());
                    if (does(pod[1]) == Does.PULLS && pod[1].position().distanceTo(still[1]) > 3) {
                        pool.succeed();
                    }
                });
    }

    /** A pod in a hollow that it can see out of is no shelter: the water lifts it over the lip, and on to its mouth. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theWaterLiftsAPodOverTheLipOfAHollow(GameTestHelper helper) {
        PodEntity[] pod = {null};
        UndertowPool.start(
                helper,
                16,
                pool -> {
                    pool.hollow(3);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pool.person("UndertowHollow", 0, 0));
                    pod[0].setPos(pod[0].position().add(0, -1, 0));
                    pool.wake();
                },
                pool -> {
                    double low = pod[0].getY() - pool.floor().getY();
                    expect(helper, pool.ticks() < LONGEST, "it should be out and coiled, it is at %.1f", low);
                    if (does(pod[0]) == Does.COILS) {
                        expect(helper, low >= -0.01, "it is out of the hollow, at %.1f", low);
                        pool.succeed();
                    }
                });
    }
}
