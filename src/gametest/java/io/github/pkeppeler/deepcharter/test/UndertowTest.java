package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.UndertowPool;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Undertow (#922): what wakes it, how its water carries a pod and what keeps it off, what its
 * coils cost and what ends them, whose blow a charge is, and what is kept of it. Each runs in a flooded hall in the
 * Basin ({@link UndertowPool}).
 */
public class UndertowTest {
    private static final UndertowTuning TUNING = UndertowTuning.DEFAULT;
    /** The most ticks a test takes in its hall: three times from the waking to the end of a first draw. */
    private static final int LONGEST = 2000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + UndertowPool.MOST_TURNS * LONGEST;

    private static boolean told(MockPlayer person, String key) {
        return Stream.concat(person.actionBarMessages().stream(), person.chatMessages().stream())
                .map(Component::getContents)
                .anyMatch(line -> line instanceof TranslatableContents contents
                        && contents.getKey().equals("creature.deepcharter." + key));
    }

    private static UndertowData.Record record(UndertowPool pool, CharterId charter) {
        return UndertowData.of(pool.level().getServer(), charter);
    }

    private static Does does(PodEntity pod) {
        return UndertowSigns.of(pod).does();
    }

    /** A blast one block across at {@code at}. */
    private static void blast(UndertowPool pool, Vec3 at) {
        Undertow.blasted(pool.level(), AABB.ofSize(at, 1, 1, 1));
    }

    /**
     * Hands off, a pod is warned, sees the silt go for three seconds, is drawn in and coiled. Nothing is lost before
     * the grace is over; the drill key then cuts it out, for a few points of hull and one blow.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodIsDrawnInAndCoiledAndTheDrillCutsItOut(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        CharterId[] charter = {null};
        int[] at = {-1, -1, -1};
        Vec3[] still = {null};
        UndertowPool.start(
                helper,
                0,
                pool -> {
                    pilot[0] = pool.person("UndertowPilot", 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot[0]);
                    pool.wake();
                    still[0] = pod[0].position();
                },
                pool -> {
                    int now = pool.ticks();
                    float hull = pod[0].hull() / pod[0].maxHull();
                    Does does = does(pod[0]);
                    expect(helper, now < LONGEST, "it should be over by now, it %s", does);
                    if (does == Does.DRIFTS && at[0] < 0) {
                        at[0] = now;
                        expect(
                                helper,
                                now >= TUNING.stirTicks() + TUNING.circleTicks() - 2,
                                "it gives warning before it draws, it drew after %s ticks",
                                now);
                    }
                    if (does == Does.DRIFTS) {
                        expect(
                                helper,
                                pod[0].position().distanceTo(still[0]) < 0.01,
                                "the silt goes before the pod does");
                        Vec3 toMouth =
                                pool.mouth().orElseThrow().subtract(still[0]).multiply(1, 0, 1);
                        expect(
                                helper,
                                UndertowSigns.of(pod[0]).flow().normalize().dot(toMouth.normalize()) > 0.95,
                                "the silt drifts to where it lies");
                    }
                    if (does == Does.PULLS && at[1] < 0) {
                        at[1] = now;
                        expect(
                                helper,
                                now - at[0] >= 58,
                                "three seconds of silt before the pull, there were %s ticks",
                                now - at[0]);
                    }
                    if (does == Does.COILS && at[2] < 0) {
                        at[2] = now;
                        expect(helper, hull >= 1, "the draw costs no hull, %s is left", hull);
                    }
                    if (at[2] >= 0 && now - at[2] == TUNING.coil().graceTicks() - 3) {
                        expect(helper, hull >= 1, "the grace costs no hull, %s is left", hull);
                        pilot[0].setInput(Inputs.SPRINT);
                    }
                    if (at[2] >= 0 && does == Does.NOTHING && told(pilot[0], "undertow_cut_free")) {
                        expect(
                                helper,
                                hull < 1 && hull >= 0.85f,
                                "cutting out after the grace costs a little hull, %s is left",
                                hull);
                        expect(
                                helper,
                                Math.abs(record(pool, charter[0]).driven()
                                                - 1f / TUNING.will().whole(1))
                                        < 0.001,
                                "cutting out is one blow, it is %s down",
                                record(pool, charter[0]).driven());
                        expect(helper, told(pilot[0], "undertow_wakes"), "the crew is told what wakes");
                        pool.succeed();
                    }
                });
    }

    /** Rock between a pod and where it lies keeps the water off, and the gauges say so. */
    @GameTest(maxTicks = MAX_TICKS)
    public void rockKeepsTheWaterOff(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        PodEntity[] pod = {null, null};
        Vec3[] still = {null};
        boolean[] open = {false};
        UndertowPool.start(
                helper,
                1,
                pool -> {
                    crew[0] = pool.person("UndertowSheltered", 0, 0);
                    crew[1] = pool.person("UndertowOpen", 0, 6);
                    // A bore of its own, shut on three sides and over it, open to the north, where the other lies.
                    pool.pillar(-6, -3, -2, 3);
                    pool.pillar(3, -3, 7, 3);
                    pool.pillar(-6, -7, 7, -3);
                    pool.pillar(-6, 3, 7, 4);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, crew[0]);
                    pod[1] = pool.pod(PodRegistry.POD, 0.5, 12.5, crew[1]);
                    pool.wake();
                    still[0] = pod[0].position();
                },
                pool -> {
                    open[0] |= does(pod[1]) == Does.PULLS;
                    expect(
                            helper,
                            pod[0].position().distanceTo(still[0]) < 0.01,
                            "a pod with rock round it stays, it went to %s",
                            pod[0].position());
                    expect(helper, does(pod[0]) != Does.PULLS, "nothing pulls a pod with rock round it");
                    if (open[0] && does(pod[1]) == Does.COILS) {
                        pool.succeed();
                    }
                    expect(helper, pool.ticks() < LONGEST, "the pod in the open should be drawn in");
                });
    }

    /** Leaving the seat is no cheaper than cutting, and it is no blow. */
    @GameTest(maxTicks = MAX_TICKS)
    public void anEmptyPodIsHeldAWhileAndItsReleaseIsNoBlow(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        CharterId[] charter = {null};
        int[] coiled = {-1};
        UndertowPool.start(
                helper,
                2,
                pool -> {
                    pilot[0] = pool.person("UndertowLeaver", 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot[0]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (coiled[0] < 0 && does(pod[0]) == Does.COILS) {
                        coiled[0] = pool.ticks();
                        pilot[0].player().stopRiding();
                    }
                    if (coiled[0] >= 0 && does(pod[0]) == Does.NOTHING) {
                        int cutting = TUNING.coil().coils() * TUNING.coil().cutTicks();
                        expect(
                                helper,
                                pool.ticks() - coiled[0] > cutting,
                                "it holds an empty pod %s ticks, cutting takes %s",
                                pool.ticks() - coiled[0],
                                cutting);
                        expect(helper, record(pool, charter[0]).driven() == 0, "leaving the seat is no blow");
                        pool.succeed();
                    }
                });
    }

    /**
     * A charge on its body while it draws is a blow for the charter there that is not done with it. It then throws the
     * water: the pod in the open is warned, carried off and strikes rock at the end of a long run.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeOnItsBodyIsABlowAndItThrowsTheWater(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        CharterId[] charter = {null};
        int[] struck = {-1};
        boolean[] warned = {false};
        boolean[] thrown = {false};
        UndertowPool.start(
                helper,
                3,
                pool -> {
                    pilot[0] = pool.person("UndertowGunner", 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot[0]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (struck[0] < 0 && does(pod[0]) == Does.PULLS) {
                        blast(pool, pod[0].position().add(0, 1, 0));
                        expect(helper, record(pool, charter[0]).driven() == 0, "a blast far from it is no blow");
                        blast(pool, pool.mouth().orElseThrow());
                        struck[0] = pool.ticks();
                        expect(helper, record(pool, charter[0]).driven() > 0, "a blast on its body is a blow");
                        float once = record(pool, charter[0]).driven();
                        blast(pool, pool.body().getFirst());
                        expect(helper, record(pool, charter[0]).driven() == once, "two blasts at once are one blow");
                    }
                    if (struck[0] < 0) {
                        return;
                    }
                    warned[0] |= does(pod[0]) == Does.GATHERS;
                    if (does(pod[0]) == Does.THROWS && !thrown[0]) {
                        thrown[0] = true;
                        expect(helper, warned[0], "the throw is warned of");
                        expect(
                                helper,
                                pool.ticks() - struck[0] >= TUNING.thrash().warnTicks(),
                                "by three seconds, it was %s ticks",
                                pool.ticks() - struck[0]);
                    }
                    if (thrown[0] && does(pod[0]) == Does.NOTHING) {
                        float hull = pod[0].hull() / pod[0].maxHull();
                        float most = TUNING.thrash().hullShare();
                        expect(helper, hull >= 1 - most - 0.001f, "the throw costs at most %s, %s is left", most, hull);
                        pool.succeed();
                    }
                });
    }
}
