package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.BossFightFlag;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.repair.ChargeLauncher;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.ProcessorTime;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.UndertowPool;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToIntBiFunction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Undertow (#922): what wakes it, how its water carries a pod and what keeps it off, what its
 * coils cost and what ends them, whose blow a charge is, and what is kept of it. Each runs in a flooded hall in the
 * Basin ({@link UndertowPool}).
 */
public class UndertowTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(UndertowTest.class);
    private static final UndertowTuning TUNING = UndertowTuning.DEFAULT;
    /** The most ticks a test takes in its hall: some draws from the waking on, or one and the wait for it to sleep. */
    private static final int LONGEST = 3000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + UndertowPool.MOST_TURNS * LONGEST;

    /** By then all of it has followed its head to the first pod, wherever on its circle it began. */
    private static final int COMES_BY = TUNING.stirTicks() + 2 * TUNING.circleTicks();

    /** How far down the middle of a pod's own bore it stays. */
    private static final int DOWN_BORE = UndertowPool.BED - 1;

    /** The most ticks until it pulls at a pod in the open: a circle, a look all round, and the silt. */
    private static final int PULLED_BY = 950;

    /** The most ticks a whole fight takes, and what a test of one may wait for its turn and its end. */
    private static final int LONG_FIGHT = 8000;

    private static final int LONG_MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + UndertowPool.MOST_TURNS * LONG_FIGHT;

    /** Ticks after which the water of a new hall has settled: until then it would run into a hole in the floor. */
    private static final int SETTLED_TICKS = 40;

    /** Ticks between two pings of a robot navigator, and ticks a robot operator takes to shoot at a mark. */
    private static final int ROBOT_PING_TICKS = 120;

    private static final int ROBOT_LATE_TICKS = 40;

    /** Blocks from its mouth at which a lone pilot sets off a charge: before it closes round the pod. */
    private static final double CHARGE_BLOCKS = 7;

    private static boolean told(MockPlayer person, String key) {
        return timesTold(person, key) > 0;
    }

    private static long timesTold(MockPlayer person, String key) {
        return times(person.actionBarMessages(), key) + times(person.chatMessages(), key);
    }

    private static long times(List<Component> lines, String key) {
        return lines.stream()
                .map(Component::getContents)
                .filter(line -> line instanceof TranslatableContents contents
                        && contents.getKey().equals("creature.deepcharter." + key))
                .count();
    }

    private static BossData.Record record(UndertowPool pool, CharterId charter) {
        return UndertowData.of(pool.level().getServer(), charter);
    }

    private static Does does(PodEntity pod) {
        return UndertowSigns.of(pod).does();
    }

    /** A blast one block across at {@code at}. */
    private static void blast(UndertowPool pool, Vec3 at) {
        PodCharge.BLASTED.invoker().onBlasted(pool.level(), AABB.ofSize(at, 1, 1, 1), false);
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
        boolean[] voiced = {false};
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
                    boolean voice = PodListening.VOICES.invoker().voices(pool.level()).stream()
                            .anyMatch(heard -> heard.kind().getPath().equals("undertow")
                                    && heard.at().distanceTo(Vec3.atCenterOf(pool.floor())) < UndertowPool.APART / 2.0);
                    if (does == Does.DRIFTS || does == Does.PULLS || does == Does.COILS) {
                        expect(helper, !voice, "a listener hears nothing of it while it lies still, it %s", does);
                    }
                    voiced[0] |= voice;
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
                        // How to cut free is said once: a line that can wait must not cover it (#2736).
                        expect(helper, PlayerHolds.any(pilot[0].player()), "a coiled pod holds its pilot");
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
                        expect(helper, voiced[0], "a listener hears it swim");
                        expect(
                                helper,
                                pilot[0].actionBarMessages().stream()
                                        .map(Component::getContents)
                                        .anyMatch(line -> line instanceof TranslatableContents contents
                                                && contents.getKey().equals("creature.deepcharter.undertow_pulls_pod")),
                                "with a stock console, which the depth has blinded, the action bar warns the pilot");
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
        Vec3[] still = {null, null};
        boolean[] went = {false};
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
                    still[1] = pod[1].position();
                },
                pool -> {
                    expect(
                            helper,
                            pod[0].position().distanceTo(still[0]) < 0.01,
                            "a pod with rock round it stays, it went to %s",
                            pod[0].position());
                    expect(helper, does(pod[0]) != Does.PULLS, "nothing pulls a pod with rock round it");
                    if (does(pod[0]) == Does.SHELTERED && pool.mouth().isPresent()) {
                        Vec3 flow = UndertowSigns.of(pod[0]).flow();
                        Vec3 way = pool.mouth().orElseThrow().subtract(pod[0].position());
                        expect(helper, flow.dot(way) > 0, "behind rock the silt still goes to it, it goes %s", flow);
                        went[0] = true;
                    }
                    if (does(pod[1]) == Does.PULLS && pod[1].position().distanceTo(still[1]) > 3) {
                        expect(helper, went[0], "the pod behind rock saw the silt go by");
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
        Vec3[] from = {Vec3.ZERO};
        float[] hullBefore = {0};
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
                        // Rock for it to strike, a long run off, the way it is thrown.
                        from[0] = pod[0].position();
                        hullBefore[0] = pod[0].hull();
                        Vec3 at = from[0].add(UndertowSigns.of(pod[0])
                                        .flow()
                                        .normalize()
                                        .scale(9))
                                .subtract(Vec3.atLowerCornerOf(pool.floor()));
                        int x = (int) Math.floor(at.x);
                        int z = (int) Math.floor(at.z);
                        pool.pillar(x - 1, z - 1, x + 1, z + 1);
                        expect(helper, warned[0], "the throw is warned of");
                        expect(
                                helper,
                                pool.ticks() - struck[0] >= TUNING.thrash().warnTicks(),
                                "by three seconds, it was %s ticks",
                                pool.ticks() - struck[0]);
                    }
                    if (thrown[0] && does(pod[0]) == Does.NOTHING) {
                        expect(helper, told(pilot[0], "undertow_short"), "the far blast was said to fall short");
                        float hull = pod[0].hull() / pod[0].maxHull();
                        float most = TUNING.thrash().hullShare();
                        double run = pod[0].position().distanceTo(from[0]);
                        expect(helper, run > TUNING.thrash().freeRun(), "it is thrown a long way, %.1f blocks", run);
                        float lost = (hullBefore[0] - pod[0].hull()) / pod[0].maxHull();
                        expect(helper, lost > 0.01f, "rock at the end of it costs hull, it lost %s", lost);
                        expect(helper, hull >= 1 - most - 0.001f, "the throw costs at most %s, %s is left", most, hull);
                        pool.succeed();
                    }
                });
    }

    /** Two charters in one lair: a blow counts for each that is not done with it, and one that is done stays so. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBlowCountsForEachCrewThatIsNotDoneWithIt(GameTestHelper helper) {
        MockPlayer[] far = {null};
        MockPlayer[] crew = {null, null};
        CharterId[] charter = {null, null};
        int[] step = {0, 0};
        UndertowPool.start(
                helper,
                4,
                pool -> {
                    crew[0] = pool.person("UndertowDone", 0, 0);
                    crew[1] = pool.person("UndertowNew", 0, 6);
                    charter[0] = pool.found(crew[0]);
                    charter[1] = pool.found(crew[1]);
                    UndertowData.update(pool.level().getServer(), charter[0], record -> new BossData.Record(1f, true));
                    pool.pod(PodRegistry.POD, 0.5, 0.5, crew[0]);
                    pool.pod(PodRegistry.POD, 0.5, 6.5, crew[1]);
                    expect(
                            helper,
                            !Undertow.guards(crew[0].player(), pool.floor()),
                            "it guards nothing from a crew that is done with it");
                    expect(helper, pool.body().isEmpty(), "and does not wake for them");
                    expect(helper, Undertow.guards(crew[1].player(), pool.floor()), "it guards from one that is not");
                    expect(helper, !pool.body().isEmpty(), "and wakes");
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (pool.ticks() == 1) {
                        // In the Basin, past its waters.
                        far[0] = pool.person("UndertowFar", UndertowTuning.DEFAULT.lairBlocks() + 28, 0);
                        far[0].player().setNoGravity(true);
                        far[0].player().setPermanentlyInvulnerable(true);
                    }
                    if (pool.ticks() == 5) {
                        expect(
                                helper,
                                BossFightFlag.on(crew[0].player()) && BossFightFlag.on(crew[1].player()),
                                "everyone in its waters is in the fight (#2804)");
                        expect(helper, !BossFightFlag.on(far[0].player()), "who is out of its waters is not");
                    }
                    if (step[1] > 0 && pool.ticks() == step[1] + 5) {
                        expect(
                                helper,
                                !BossFightFlag.on(crew[0].player()) && !BossFightFlag.on(crew[1].player()),
                                "nobody is in a fight that is over, while it sinks");
                    }
                    if (step[0] == 0 && pool.mouth().isPresent()) {
                        blast(pool, pool.mouth().orElseThrow());
                        float share = 1f / TUNING.will().whole(2);
                        expect(
                                helper,
                                Math.abs(record(pool, charter[1]).driven() - share) < 0.001,
                                "with two pods there a blow is %s of the way for the new crew, it is %s",
                                share,
                                record(pool, charter[1]).driven());
                        expect(helper, record(pool, charter[0]).isBeaten(), "the other crew stays done with it");
                        UndertowData.update(
                                pool.level().getServer(), charter[1], record -> new BossData.Record(0.95f, false));
                        step[0] = pool.ticks();
                    }
                    if (step[0] > 0 && step[1] == 0 && pool.ticks() > step[0] + 5) {
                        if (pool.mouth().isEmpty()) {
                            float before = record(pool, charter[1]).driven();
                            blast(pool, pool.body().get(6));
                            expect(
                                    helper,
                                    record(pool, charter[1]).driven() == before,
                                    "it slides off a blast while it does not lie still");
                            return;
                        }
                        blast(pool, pool.mouth().orElseThrow());
                        expect(helper, record(pool, charter[1]).isBeaten(), "the last blow drives it down");
                        step[1] = pool.ticks();
                    }
                    if (step[1] > 0 && pool.ticks() - step[1] > TUNING.sinkTicks() + 5) {
                        expect(helper, pool.body().isEmpty(), "it has gone down");
                        expect(helper, told(crew[0], "undertow_struck"), "the crew that helped is told of each blow");
                        expect(helper, told(crew[1], "undertow_guards"), "the new crew is told what it guards");
                        expect(helper, told(crew[1], "undertow_over"), "and that it is gone");
                        expect(
                                helper,
                                !Undertow.guards(crew[1].player(), pool.floor())
                                        && pool.body().isEmpty(),
                                "it never wakes for them again");
                        pool.succeed();
                    }
                });
    }

    /** A decoy draws it off the pod, and it lies round the decoy, still, for a charge. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDecoyHoldsItStillAwayFromThePod(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        CharterId[] charter = {null};
        PodEntity[] pod = {null};
        Vec3[] decoy = {null};
        UndertowPool.start(
                helper,
                5,
                pool -> {
                    pilot[0] = pool.person("UndertowLurer", 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    pod[0] = pool.pod(PodRegistry.POD, -14.5, 0.5, pilot[0]);
                    decoy[0] = pool.decoy(14, 0, LONGEST);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should lie round the decoy by now");
                    expect(helper, does(pod[0]) != Does.PULLS, "it goes to the decoy, not the pod");
                    if (pool.mouth().filter(at -> at.distanceTo(decoy[0]) < 3).isPresent()) {
                        blast(pool, decoy[0].add(0, 1, 0));
                        expect(helper, record(pool, charter[0]).driven() > 0, "a charge at the decoy is a blow");
                        pool.succeed();
                    }
                });
    }

    /**
     * What a ping shows of it: the parts of its body within the ping's range and none beyond; with the next ping, the
     * last one's as its ghost; and while it draws, its mouth, which can be marked.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPingShowsItsBodyThenItsGhostThenItsMouth(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null};
        int[] step = {0};
        List<UndertowSigns.Part> first = new ArrayList<>();
        UndertowPool.start(
                helper,
                6,
                pool -> {
                    pilot[0] = pool.person("UndertowPinger", 0, 0);
                    pod[0] = pool.pod(PodRegistry.PROSPECTOR, 0.5, 0.5, pilot[0]);
                    expect(helper, PodSonar.ping(pod[0]) == PodSonar.Result.PINGED, "the pod pings");
                    expect(
                            helper,
                            UndertowSigns.picture(pod[0]).body().isEmpty(),
                            "a ping shows nothing where it sleeps");
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (step[0] == 0 && pool.ticks() == TUNING.stirTicks() + 20) {
                        expect(helper, PodSonar.ping(pod[0]) == PodSonar.Result.PINGED, "the pod pings");
                        UndertowSigns.Picture picture = UndertowSigns.picture(pod[0]);
                        expect(helper, picture.body().size() > 3, "the ping shows its body");
                        expect(helper, picture.before().isEmpty(), "with no ghost yet");
                        expect(helper, picture.mouth().isEmpty(), "and no mouth while it swims");
                        for (UndertowSigns.Part part : picture.body()) {
                            expect(
                                    helper,
                                    part.at().distanceTo(pod[0].position())
                                            <= SonarTuning.DEFAULT.rangeBlocks() + part.girth() + 0.01,
                                    "nothing shows beyond the ping's range");
                        }
                        first.addAll(picture.body());
                        step[0] = 1;
                    }
                    if (step[0] == 1 && pool.ticks() == TUNING.stirTicks() + 110) {
                        expect(helper, PodSonar.ping(pod[0]) == PodSonar.Result.PINGED, "the pod pings again");
                        expect(
                                helper,
                                UndertowSigns.picture(pod[0]).before().equals(first),
                                "the last ping's body is the ghost of the next");
                        step[0] = 2;
                    }
                    if (step[0] == 2 && does(pod[0]) == Does.PULLS) {
                        expect(helper, PodSonar.ping(pod[0]) == PodSonar.Result.PINGED, "the pod pings a third time");
                        Vec3 mouth = pool.mouth().orElseThrow();
                        expect(
                                helper,
                                UndertowSigns.picture(pod[0]).mouth().equals(Optional.of(mouth)),
                                "the ping shows its mouth");
                        expect(
                                helper,
                                PodSonar.mark(pod[0], BlockPos.containing(mouth.subtract(0, 2.5, 0)))
                                        == PodSonar.MarkResult.MARKED,
                                "and the floor under it can be marked");
                        pool.succeed();
                    }
                });
    }

    /**
     * Whoever meets it is told once what it is and what to do, one who comes after the waking too. A pilot who reads
     * the gauges is told in the chat: the action bar would lie across the plate with the warnings.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void eachPlayerIsTaughtOnceAndNoLineLiesOverTheGauges(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        PodEntity[] pod = {null};
        int[] at = {-1, -1};
        UndertowPool.start(
                helper,
                18,
                pool -> {
                    crew[0] = pool.person("UndertowPupil", 0, 0);
                    CharterId charter = pool.found(crew[0]);
                    pod[0] = pool.pod(PodRegistry.PROSPECTOR, 0.5, 0.5, crew[0]);
                    pool.sealed(pod[0], charter);
                    PodComponents.install(
                            pod[0], ComponentItems.mint(pool.level().getServer(), ComponentTrack.CONSOLE, 3, charter));
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (at[0] < 0 && does(pod[0]) == Does.PULLS) {
                        at[0] = pool.ticks();
                        crew[1] = pool.person("UndertowLate", 4, 4);
                    }
                    if (at[0] >= 0 && pool.ticks() == at[0] + 5) {
                        expect(helper, timesTold(crew[1], "undertow_wakes") == 1, "a late joiner is told what it is");
                        crew[1].leave();
                    }
                    if (does(pod[0]) == Does.COILS) {
                        crew[0].setInput(Inputs.SPRINT);
                    }
                    if (at[1] < 0 && told(crew[0], "undertow_cut_free")) {
                        at[1] = pool.ticks();
                        crew[0].releaseInput();
                        Undertow.sleep(pool.level(), pod[0].position());
                        pool.wake();
                    }
                    if (at[1] >= 0 && pool.ticks() == at[1] + 5) {
                        expect(helper, timesTold(crew[0], "undertow_wakes") == 1, "the lesson is given once");
                        expect(helper, timesTold(crew[0], "undertow_back") == 1, "then how far down it is");
                        List<String> over = crew[0].actionBarMessages().stream()
                                .map(Component::getContents)
                                .filter(TranslatableContents.class::isInstance)
                                .map(line -> ((TranslatableContents) line).getKey())
                                .filter(key -> key.contains("undertow"))
                                .toList();
                        expect(helper, over.isEmpty(), "none of its lines lies over the gauges, got %s", over);
                        pool.succeed();
                    }
                });
    }

    /** A pod it sank is no trap: it rests once nobody is there, and a tug then brings the wreck away untouched. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTugBringsAWreckOutOfItsWatersWhileItRests(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        PodEntity[] pod = {null, null};
        Vec3[] from = {null};
        boolean[] lost = {false};
        int[] at = {-1};
        UndertowPool.start(
                helper,
                19,
                pool -> {
                    crew[0] = pool.person("UndertowLost", 0, 0);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, crew[0]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the wreck should be out by now");
                    if (does(pod[0]) == Does.COILS && !Wrecks.isWreck(pod[0])) {
                        pod[0].setHull(1);
                    }
                    if (!lost[0] && Wrecks.isWreck(pod[0])) {
                        lost[0] = true;
                        crew[0].leave();
                    }
                    if (lost[0] && at[0] < 0 && pool.body().isEmpty()) {
                        at[0] = pool.ticks();
                        from[0] = pod[0].position();
                        crew[1] = pool.person("UndertowTug", 0, 5);
                        // Beside the wreck, on the side of the hall's middle: within the cable's reach.
                        double x = from[0].x - pool.floor().getX();
                        double z = from[0].z - pool.floor().getZ();
                        pod[1] = pool.pod(PodRegistry.TUG, x, z > 0 ? z - 4 : z + 4, crew[1]);
                        PodTowing.attach(pod[1], pod[0]);
                        crew[1].setInput(Inputs.JUMP);
                    }
                    if (at[0] >= 0) {
                        expect(helper, pool.body().isEmpty(), "it rests while the tug is at work");
                        expect(helper, PodTowing.isTowed(pod[0]), "the wreck is on the cable");
                        if (pod[0].position().distanceTo(from[0]) > 2) {
                            pool.succeed();
                        }
                    }
                });
    }

    /** While it is awake no limpet comes to a drill in its waters, though the first roll would send one. */
    @GameTest(maxTicks = MAX_TICKS)
    public void noLimpetComesToADrillWhileItIsAwake(GameTestHelper helper) {
        PodEntity[] pod = {null};
        UndertowPool.start(
                helper,
                24,
                pool -> {
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pool.person("UndertowDrill", 0, 0));
                    pool.wake();
                },
                pool -> {
                    if (pool.ticks() != 5) {
                        return;
                    }
                    expect(helper, pod[0].isInWater(), "it drills under water");
                    Limpets.seed(pod[0], RandomSource.create(luckySeed()));
                    pod[0].setDrilling(true);
                    int ticks = LimpetTuning.DEFAULT.warmTicks() + LimpetTuning.DEFAULT.checkTicks();
                    // On for this one tick, in which the test ends: no other test of the batch is met by a mob.
                    MinecraftServer server = pool.level().getServer();
                    TestCleanups.onFinish(helper, () -> server.getGameRules().set(GameRules.SPAWN_MOBS, false, server));
                    server.getGameRules().set(GameRules.SPAWN_MOBS, true, server);
                    for (int tick = 0; tick < ticks; tick++) {
                        PodEvents.AFTER_TICK.invoker().afterTick(pod[0]);
                    }
                    pod[0].setDrilling(false);
                    int limpets = pool.level()
                            .getEntities(
                                    CreatureRegistry.LIMPET,
                                    pod[0].getBoundingBox().inflate(UndertowPool.HALF),
                                    limpet -> true)
                            .size();
                    expect(
                            helper,
                            limpets == 0 && PodLimpets.of(pod[0]).grips().isEmpty(),
                            "no limpet comes, %s came",
                            limpets);
                    pool.succeed();
                });
    }

    /** A seed whose first roll sends a limpet, whatever the zone. */
    private static long luckySeed() {
        for (long seed = 0; seed < 10_000; seed++) {
            if (RandomSource.create(seed).nextDouble() < LimpetTuning.DEFAULT.chance(0)) {
                return seed;
            }
        }
        throw new IllegalStateException("no seed rolls under " + LimpetTuning.DEFAULT.chance(0));
    }

    /**
     * Driven down is for good: a pilot who is away for a moment while it sinks does not find it again, and a server
     * that stops then does not save it as awake.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void onceDrivenDownItNeverComesBackAtACrewThatWasAway(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        MockPlayer[] next = {null};
        CharterId[] charter = {null};
        PodEntity[] pod = {null};
        int[] over = {-1};
        UndertowPool.start(
                helper,
                20,
                pool -> {
                    pilot[0] = pool.person("UndertowVictor", 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    UndertowData.update(
                            pool.level().getServer(), charter[0], record -> new BossData.Record(0.95f, false));
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot[0]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (over[0] < 0 && does(pod[0]) == Does.PULLS) {
                        over[0] = pool.ticks();
                        blast(pool, pool.mouth().orElseThrow());
                        expect(helper, record(pool, charter[0]).isBeaten(), "the last blow drives it down");
                        expect(
                                helper,
                                !pool.level()
                                        .getServer()
                                        .getDataStorage()
                                        .computeIfAbsent(UndertowData.TYPE)
                                        .isAwakeAt(GlobalPos.of(pool.level().dimension(), pool.floor())),
                                "from then on it is not saved as awake");
                        // Another crew that reaches for what it lay round meanwhile.
                        next[0] = pool.person("UndertowNext", 3, 3);
                        pool.found(next[0]);
                        expect(helper, Undertow.guards(next[0].player(), pool.floor()), "it is not theirs yet");
                        pilot[0].player().setGameMode(GameType.SPECTATOR);
                    }
                    if (over[0] < 0) {
                        return;
                    }
                    int since = pool.ticks() - over[0];
                    if (since == 10) {
                        expect(helper, told(next[0], "undertow_sinking"), "they are told that it is on its way down");
                        next[0].leave();
                        pilot[0].player().setGameMode(GameType.SURVIVAL);
                    }
                    Does does = does(pod[0]);
                    expect(helper, does == Does.NOTHING, "nothing of it is left for the pod, it %s", does);
                    if (since > TUNING.sinkTicks() + 5) {
                        expect(helper, pool.body().isEmpty(), "and it is gone");
                        pool.succeed();
                    }
                });
    }

    /**
     * A server that stops while it is awake finds it awake, and it warns first. It is one creature: a second lair never
     * opens so near that the two would share water.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRestartFindsItAwakeAndNoSecondOneOpensBesideIt(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer[] back = {null};
        UndertowPool.start(
                helper,
                21,
                pool -> {
                    back[0] = pool.person("UndertowRestart", 0, 0);
                    pool.found(back[0]);
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, back[0]);
                    pool.wake();
                },
                pool -> {
                    Vec3 middle = Vec3.atCenterOf(pool.floor());
                    if (pool.ticks() == 3) {
                        BlockPos beside = pool.floor().offset((int) (1.5 * TUNING.lairBlocks()), 0, 0);
                        Undertow.wake(pool.level(), beside);
                        expect(
                                helper,
                                Undertow.body(pool.level(), Vec3.atCenterOf(beside))
                                        .isEmpty(),
                                "none wakes a lair and a half off");
                        expect(helper, Undertow.guards(back[0].player(), beside), "it guards there too");
                        BlockPos west = pool.floor().offset(-(int) (1.5 * TUNING.lairBlocks()), 0, 0);
                        expect(helper, Undertow.guards(back[0].player(), west), "and on the other side");
                        expect(helper, does(pod[0]) == Does.STIRS, "it stirs, it %s", does(pod[0]));
                        Undertow.forget(pool.level(), middle);
                        expect(helper, pool.body().isEmpty() && does(pod[0]) == Does.NOTHING, "the server stops");
                        Undertow.wakeAgain(pool.level().getServer());
                        expect(helper, !pool.body().isEmpty(), "and starts again with it awake");
                    }
                    if (pool.ticks() == 6) {
                        expect(helper, does(pod[0]) == Does.STIRS, "it warns first, it %s", does(pod[0]));
                        List<Object> way = back[0].chatMessages().stream()
                                .map(Component::getContents)
                                .filter(TranslatableContents.class::isInstance)
                                .map(TranslatableContents.class::cast)
                                .filter(line -> line.getKey().equals("creature.deepcharter.undertow_elsewhere"))
                                .map(line -> line.getArgs()[0] + " " + ((Component) line.getArgs()[1]).getContents())
                                .<Object>map(String::valueOf)
                                .toList();
                        expect(
                                helper,
                                way.size() == 2
                                        && way.stream()
                                                .allMatch(one -> one.toString().startsWith("108 "))
                                        && way.getFirst().toString().contains("point.w'")
                                        && way.getLast().toString().contains("point.e'"),
                                "they are told how far and which way it is awake, got %s",
                                way);
                        pool.succeed();
                    }
                });
    }

    /**
     * The Lymphium's node on the Basin's floor: a hand on it wakes the Undertow and gets nothing. The chat says why,
     * once however often they press, for a crew that meets it and for one that has: the action bar has its warning.
     * Once their charter has driven it down the node gives. A pack with no room for the vial wakes nothing.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theLymphiumIsTheirsOnceTheyHaveDrivenItDown(GameTestHelper helper) {
        MockPlayer[] taker = {null};
        boolean[] wokeForNothing = {false};
        CharterId[] charter = {null};
        UndertowPool.start(
                helper,
                25,
                pool -> {
                    taker[0] = pool.person("UndertowTaker", 0, 0);
                    charter[0] = pool.found(taker[0]);
                    pool.level().setBlock(pool.floor(), LymphiumNodeBlock.underWater(), 2);
                    Inventory pack = taker[0].player().getInventory();
                    for (int slot = 0; pack.getFreeSlot() >= 0; slot++) {
                        pack.setItem(slot, new ItemStack(Items.STONE));
                    }
                    useNode(pool, taker[0]);
                    wokeForNothing[0] = !pool.body().isEmpty();
                    pack.clearContent();
                    for (int press = 0; press < 5; press++) {
                        useNode(pool, taker[0]);
                    }
                    expect(helper, lymphium(taker[0]) == 0, "it is not theirs yet");
                    expect(helper, !pool.body().isEmpty(), "and a hand on it wakes the Undertow");
                },
                pool -> {
                    expect(helper, !wokeForNothing[0], "a full pack could not take the vial, and wakes nothing");
                    if (pool.ticks() == 5) {
                        expectRefused(helper, taker[0], 1);
                        expect(helper, timesTold(taker[0], "undertow_wakes") == 1, "they meet it for the first time");
                    }
                    if (pool.ticks() == 70) {
                        Undertow.sleep(pool.level(), Vec3.atCenterOf(pool.floor()));
                        useNode(pool, taker[0]);
                    }
                    if (pool.ticks() == 75) {
                        expectRefused(helper, taker[0], 2);
                        expect(helper, timesTold(taker[0], "undertow_back") == 1, "they have had the lesson");
                        UndertowData.update(
                                pool.level().getServer(), charter[0], was -> new BossData.Record(1, was.heard()));
                        useNode(pool, taker[0]);
                        expect(helper, lymphium(taker[0]) == 1, "once it is driven down the node gives them one");
                        pool.succeed();
                    }
                });
    }

    /** The chat has said why {@code times} times, and the action bar as often that it stirs. */
    private static void expectRefused(GameTestHelper helper, MockPlayer who, int times) {
        long why = times(who.chatMessages(), "undertow_guards");
        long stirs = times(who.actionBarMessages(), "undertow_stirs");
        expect(helper, why == times, "the chat says why %s times, not %s", times, why);
        expect(helper, stirs == times, "the bar says that it stirs %s times, not %s", times, stirs);
    }

    private static void useNode(UndertowPool pool, MockPlayer who) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pool.floor()), Direction.UP, pool.floor(), false);
        pool.level().getBlockState(pool.floor()).useWithoutItem(pool.level(), who.player(), hit);
    }

    private static int lymphium(MockPlayer who) {
        return who.player().getInventory().countItem(LayerItems.LYMPHIUM);
    }

    /** Whoever has no charter cannot take what it guards: they are told so, and it does not wake for them. */
    @GameTest(maxTicks = MAX_TICKS)
    public void whoHasNoCharterIsToldToSignOn(GameTestHelper helper) {
        MockPlayer[] stray = {null};
        UndertowPool.start(
                helper,
                22,
                pool -> {
                    stray[0] = pool.person("UndertowStray", 0, 0);
                    expect(helper, Undertow.guards(stray[0].player(), pool.floor()), "it is not theirs to take");
                    expect(helper, pool.body().isEmpty(), "and it does not wake");
                },
                pool -> {
                    if (pool.ticks() == 3) {
                        expect(helper, told(stray[0], "undertow_no_charter"), "they are told that it takes a charter");
                        pool.succeed();
                    }
                });
    }

    /**
     * The operator's own shot, from the seat and under water, at the mark on its mouth: it is fired as soon as the
     * launcher's aim reaches there, and is a blow.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theOperatorsShotAtTheMarkIsABlow(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        CharterId[] charter = {null};
        PodEntity[] pod = {null};
        int[] fired = {-1};
        int[] struck = {-1};
        UndertowPool.start(
                helper,
                23,
                pool -> {
                    crew[0] = pool.person("UndertowFlies", 0, 0);
                    crew[1] = pool.person("UndertowFires", 0, 1);
                    charter[0] = pool.found(crew[0]);
                    pod[0] = pool.pod(PodRegistry.BADGER, 0.5, 0.5, crew[0], crew[1]);
                    pool.wake();
                },
                pool -> {
                    ServerPlayer operator = crew[1].player();
                    if (pool.ticks() == 5) {
                        PodSeats.Swap swap = PodSeats.swap(pod[0], operator, PodSeat.OPERATOR);
                        expect(helper, PodSeat.isOperator(pod[0], operator), "they take the launcher, got %s", swap);
                    }
                    expect(helper, pool.ticks() < LONGEST, "a shot should have been a blow by now");
                    if (fired[0] < 0 && (does(pod[0]) == Does.DRIFTS || does(pod[0]) == Does.PULLS)) {
                        PodSonar.ping(pod[0]);
                        Vec3 mark = PodSonar.reading(pod[0]).orElseThrow().echoes().stream()
                                .filter(echo -> echo.kind() == SonarKind.MOVED)
                                .map(echo -> Vec3.atCenterOf(echo.pos()))
                                .findFirst()
                                .orElseThrow();
                        if (aimsAt(pod[0], operator, mark)) {
                            fired[0] = pool.ticks();
                            expect(
                                    helper,
                                    ChargeUse.use(operator, Consumable.DYNAMITE).consumesAction(),
                                    "the charge is fired, the bar says %s",
                                    crew[1].actionBarMessages());
                        }
                    }
                    if (struck[0] < 0
                            && fired[0] >= 0
                            && record(pool, charter[0]).driven() > 0) {
                        struck[0] = pool.ticks();
                    }
                    if (struck[0] >= 0 && pool.ticks() == struck[0] + 3) {
                        expect(helper, told(crew[1], "undertow_struck"), "the operator is told of the blow");
                        pool.succeed();
                    }
                });
    }

    /** Turns {@code operator} until the launcher's own aim lands at {@code mark}; false when it reaches it nowhere. */
    private static boolean aimsAt(PodEntity pod, ServerPlayer operator, Vec3 mark) {
        Aim to = Aim.from(operator.getEyePosition(), mark);
        operator.setYRot(to.yaw());
        // From straight at the mark up: a far one needs an arc.
        for (float up = 0; up < 60; up += 2) {
            operator.setXRot(to.pitch() - up);
            ChargeLauncher.Aim aim = ChargeLauncher.aim(pod, operator, Consumable.DYNAMITE);
            if (aim.refusal().isEmpty()
                    && aim.at().distanceTo(mark) < TUNING.will().blastReach() - 1) {
                return true;
            }
        }
        return false;
    }

    /** Data that cannot be read never throws and is kept as it was, and the fight can be won until the server stops. */
    @GameTest
    public void unreadableDataIsKeptAndTheFightCanBeWon(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CharterId charter = new CharterId(UUID.randomUUID());
        int[] blows = {0};
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "a blow",
                () -> UndertowData.update(
                        server, charter, was -> new BossData.Record(Math.min(1, was.driven() + 0.5f), true)));
        paths.put("the end", () -> {
            boolean beaten = UndertowData.of(server, charter).isBeaten();
            blows[0]++;
            expect(helper, beaten == blows[0] > 1, "two blows of a half drive it down, after %s: %s", blows[0], beaten);
        });
        paths.put("a restart", () -> Undertow.wakeAgain(server));
        UnreadableChecks.assertSavedDataNoThrow(helper, "the Undertow", server, UndertowData.TYPE, paths);
        expect(helper, !UndertowData.of(server, charter).isBeaten(), "the world's own data knows nothing of it");
        helper.succeed();
    }

    /** A pilot who logs off in its coils loses nothing of what is done: who comes back is warned before it acts. */
    @GameTest(maxTicks = MAX_TICKS)
    public void whoComesBackIsWarnedAgainAndItIsAsFarDownAsItWas(GameTestHelper helper) {
        MockPlayer[] crew = {null, null};
        CharterId[] charter = {null};
        PodEntity[] pod = {null};
        int[] leftAt = {-1};
        UndertowPool.start(
                helper,
                7,
                pool -> {
                    crew[0] = pool.person("UndertowOff", 0, 0);
                    charter[0] = pool.found(crew[0]);
                    UndertowData.update(
                            pool.level().getServer(), charter[0], record -> new BossData.Record(0.5f, false));
                    pod[0] = pool.pod(PodRegistry.POD, 0.5, 0.5, crew[0]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should be over by now");
                    if (leftAt[0] < 0 && does(pod[0]) == Does.COILS) {
                        leftAt[0] = pool.ticks();
                        crew[0].player().stopRiding();
                        crew[0].leave();
                    }
                    if (leftAt[0] < 0) {
                        return;
                    }
                    int since = pool.ticks() - leftAt[0];
                    if (since == 10) {
                        expect(helper, does(pod[0]) == Does.NOTHING, "it holds no pod with nobody there");
                        UndertowData saved = UndertowData.CODEC
                                .encodeStart(
                                        NbtOps.INSTANCE,
                                        pool.level()
                                                .getServer()
                                                .getDataStorage()
                                                .computeIfAbsent(UndertowData.TYPE))
                                .flatMap(tag -> UndertowData.CODEC.parse(NbtOps.INSTANCE, tag))
                                .getOrThrow();
                        expect(
                                helper,
                                saved.isAwakeAt(GlobalPos.of(pool.level().dimension(), pool.floor())),
                                "a restart finds it awake there");
                        crew[1] = pool.person("UndertowBack", 0, 3);
                        expect(helper, crew[1].player().startRiding(pod[0]), "they board");
                    }
                    if (since == 14) {
                        expect(helper, does(pod[0]) == Does.STIRS, "it warns again first, it %s", does(pod[0]));
                        expect(helper, record(pool, charter[0]).driven() == 0.5f, "it is as far down as it was");
                        expect(
                                helper,
                                crew[1].soundsHeardAtPlaces().stream()
                                        .filter(heard -> heard.at().distanceTo(Vec3.atCenterOf(pool.floor())) < 1)
                                        .map(MockPlayer.PlacedSound::id)
                                        .anyMatch(DeepSound.CREATURE_UNDERTOW_STIR
                                                .event()
                                                .location()::equals),
                                "and is heard to stir again");
                        pool.succeed();
                    }
                });
    }

    /**
     * The drill on the Basin's crust wakes it, once for that charter. No pod can bore that crust before there is a
     * layer under it ({@code PodDrill}), so the drill's work is set on the pod here.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theDrillOnTheBreachWakesItOnceForACharter(GameTestHelper helper) {
        UndertowPool.start(
                helper,
                8,
                pool -> {
                    MockPlayer pilot = pool.person("UndertowBreacher", 0, 0);
                    CharterId charter = pool.found(pilot);
                    PodEntity pod = pool.pod(PodRegistry.POD, 0.5, 0.5, pilot);
                    drillAtTheFloor(pod);
                    expect(helper, pool.body().isEmpty(), "a drill on plain rock does not wake it");
                    pool.crust();
                    drillAtTheFloor(pod);
                    expect(helper, !pool.body().isEmpty(), "a drill on the crust does");
                    expect(helper, record(pool, charter).heard(), "and it has heard this charter's drill");
                    Undertow.sleep(pool.level(), pod.position());
                    drillAtTheFloor(pod);
                    expect(helper, pool.body().isEmpty(), "the same charter's drill does not wake it again");
                },
                UndertowPool::succeed);
    }

    private static void drillAtTheFloor(PodEntity pod) {
        pod.setDrilling(true);
        pod.setDrillDirection(Direction.DOWN);
        PodEvents.AFTER_TICK.invoker().afterTick(pod);
        pod.setDrilling(false);
    }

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

    /**
     * One danger at a time: a limpet on the hull counts no second while it is awake there. In a coil the operator's arm
     * takes the coils off, and the limpet stays.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void limpetsWaitAndTheArmTakesACoil(GameTestHelper helper) {
        PodEntity[] pod = {null};
        int[] coiledAt = {-1};
        UndertowPool.start(
                helper,
                15,
                pool -> {
                    pod[0] = pool.pod(PodRegistry.BADGER, 0.5, 0.5, pool.person("UndertowArm", 0, 0));
                    pool.wake();
                    PodLimpets.settle(pod[0], HullSpot.BACK);
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the pod should be coiled by now");
                    int counted = PodLimpets.of(pod[0]).grips().getFirst().held();
                    expect(helper, counted <= 1, "a limpet waits while it is awake, it is %s s on", counted);
                    expect(helper, pool.ticks() < 5 || UndertowSigns.isNear(pod[0]), "and the panels know it");
                    if (coiledAt[0] < 0 && does(pod[0]) == Does.COILS) {
                        coiledAt[0] = pool.ticks();
                        HullArm.press(pod[0]);
                    }
                    if (coiledAt[0] >= 0 && pool.ticks() - coiledAt[0] == PodLimpetTuning.DEFAULT.armTicks() + 3) {
                        expect(
                                helper,
                                Undertow.coils(pod[0]) == TUNING.coil().coils() - 1,
                                "the arm takes one coil, %s are left",
                                Undertow.coils(pod[0]));
                        expect(helper, PodLimpets.of(pod[0]).grips().size() == 1, "and leaves the limpet");
                        Undertow.sleep(pool.level(), pod[0].position());
                        expect(helper, !UndertowSigns.isNear(pod[0]), "once it sleeps the limpets count again");
                        pool.succeed();
                    }
                });
    }

    /** A tower is carried and held; what it tows comes after on its cable and is neither carried nor held itself. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aTowerIsDrawnAndItsTowFollows(GameTestHelper helper) {
        MockPlayer[] pilot = {null};
        PodEntity[] pod = {null, null};
        UndertowPool.start(
                helper,
                9,
                pool -> {
                    pilot[0] = pool.person("UndertowTower", 0, 0);
                    CharterId charter = pool.found(pilot[0]);
                    pod[0] = pool.pod(PodRegistry.PROSPECTOR, 0.5, 0.5, pilot[0]);
                    pod[1] = pool.pod(PodRegistry.POD, 0.5, 4.5);
                    pool.own(pod[0], charter);
                    pool.own(pod[1], charter);
                    PodTowing.attach(pod[0], pod[1]);
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "the tower should be coiled by now");
                    expect(helper, does(pod[1]) == Does.NOTHING, "it takes no pod on a cable");
                    if (does(pod[0]) == Does.COILS) {
                        expect(helper, PodTowing.isTowed(pod[1]), "the cable holds");
                        expect(
                                helper,
                                pod[1].distanceTo(pod[0]) < PodTowing.reach() + 4,
                                "the tow came after, it is %.1f blocks off",
                                pod[1].distanceTo(pod[0]));
                        pool.succeed();
                    }
                });
    }

    /** What a tick of it costs the server with one pod in its draw and with four, logged. */
    @GameTest(maxTicks = MAX_TICKS)
    public void whatATickCosts(GameTestHelper helper) {
        List<PodEntity> pods = new ArrayList<>();
        double[] cost = {0};
        UndertowPool.start(
                helper,
                10,
                pool -> {
                    pods.add(pool.pod(PodRegistry.POD, 0.5, 0.5, pool.person("UndertowCost0", 0, 0)));
                    pool.wake();
                },
                pool -> {
                    expect(helper, pool.ticks() < LONGEST, "it should have been measured by now");
                    if (does(pods.getFirst()) != Does.DRIFTS) {
                        return;
                    }
                    if (pods.size() == 1) {
                        cost[0] = cost(pool);
                        for (int n = 1; n < 4; n++) {
                            // Round the first, so that all four are in its reach wherever it lies.
                            Direction side = Direction.from2DDataValue(n);
                            int dx = 5 * side.getStepX();
                            int dz = 5 * side.getStepZ();
                            pods.add(pool.pod(
                                    PodRegistry.POD, 0.5 + dx, 0.5 + dz, pool.person("UndertowCost" + n, dx, dz)));
                        }
                        return;
                    }
                    if (does(pods.get(3)) == Does.DRIFTS) {
                        double four = cost(pool);
                        LOGGER.info(
                                "[undertow] a tick of its draw costs {} us with 1 pod, {} us with 4",
                                String.format(Locale.ROOT, "%.1f", cost[0]),
                                String.format(Locale.ROOT, "%.1f", four));
                        // A tick of the server is 50,000 us: this is a guard against a blunder, not the measurement.
                        expect(helper, four < 2000, "a tick with four pods costs %.0f us", four);
                        pool.succeed();
                    }
                });
    }

    /** Processor microseconds a tick of this hall's lair takes, over ticks of a draw that do not move its end on. */
    private static double cost(UndertowPool pool) {
        int rounds = 12;
        long spent = ProcessorTime.nanos(() -> {
            for (int i = 0; i < rounds; i++) {
                Undertow.tick(pool.level(), Vec3.atCenterOf(pool.floor()));
            }
        });
        return spent / 1000.0 / rounds;
    }

    /**
     * The fight is won from every seat by a robot's rules, through calls that ask for no person: it pings on a timer,
     * marks what moved, and shoots at the mark two seconds late; at the controls it holds the drill key in a coil and
     * steers nothing. Someone has to be aboard for the pod to be felt at all.
     */
    @GameTest(maxTicks = LONG_MAX_TICKS)
    public void robotsInEverySeatDriveItDown(GameTestHelper helper) {
        int[] shots = {0};
        int[] shootAt = {-1};
        BlockPos[] mark = {BlockPos.ZERO};
        wholeFight(helper, 12, PodRegistry.BADGER, "robots", (pool, pod) -> {
            if (pool.ticks() % ROBOT_PING_TICKS == 0) {
                // No tank for a robot to mind: what is measured is the fight.
                pod.setFuel(100f);
                PodSonar.ping(pod);
                PodSonar.reading(pod).orElseThrow().echoes().stream()
                        .filter(echo -> echo.kind() == SonarKind.MOVED)
                        .findFirst()
                        .ifPresent(echo -> {
                            PodSonar.mark(pod, echo.pos());
                            mark[0] = echo.pos();
                            shootAt[0] = pool.ticks() + ROBOT_LATE_TICKS;
                        });
            }
            if (pool.ticks() == shootAt[0]) {
                shots[0]++;
                blast(pool, Vec3.atCenterOf(mark[0]));
            }
            return shots[0];
        });
    }

    /** One person in the smallest pod whose cab holds that water off wins it with nothing but the drill key. */
    @GameTest(maxTicks = LONG_MAX_TICKS)
    public void aLonePilotWithTheDrillKeyDrivesItDown(GameTestHelper helper) {
        wholeFight(helper, 13, PodRegistry.PROSPECTOR, "a lone pilot", (pool, pod) -> 0);
    }

    /**
     * And so does one with charges: they let the water take them, and set off a stick of dynamite where they stand as
     * they come near its mouth. One who was too slow, and is coiled, cuts themselves out.
     */
    @GameTest(maxTicks = LONG_MAX_TICKS)
    public void aLonePilotWithChargesDrivesItDown(GameTestHelper helper) {
        int[] charges = {0};
        wholeFight(helper, 14, PodRegistry.PROSPECTOR, "a lone pilot with charges", (pool, pod) -> {
            boolean near = pool.mouth()
                    .filter(at -> at.distanceTo(pod.position()) < CHARGE_BLOCKS)
                    .isPresent();
            if (near && pod.onGround() && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
                expect(helper, ChargeUse.use(pilot, Consumable.DYNAMITE).consumesAction(), "the stick goes off");
                charges[0]++;
            }
            return charges[0];
        });
    }

    /** Plays the fight to its end with {@code others} each tick, who answer how many charges they have spent. */
    private static void wholeFight(
            GameTestHelper helper,
            int index,
            EntityType<PodEntity> type,
            String who,
            ToIntBiFunction<UndertowPool, PodEntity> others) {
        MockPlayer[] pilot = {null};
        CharterId[] charter = {null};
        PodEntity[] pod = {null};
        int[] coils = {0};
        boolean[] held = {false};
        long[] heard = {0};
        UndertowPool.start(
                helper,
                index,
                pool -> {
                    pilot[0] = pool.person("UndertowWhole" + index, 0, 0);
                    charter[0] = pool.found(pilot[0]);
                    pod[0] = pool.pod(type, 0.5, 0.5, pilot[0]);
                    pool.sealed(pod[0], charter[0]);
                    pool.wake();
                },
                pool -> {
                    boolean coiled = does(pod[0]) == Does.COILS;
                    coils[0] += coiled && !held[0] ? 1 : 0;
                    held[0] = coiled;
                    if (does(pod[0]) == Does.DRIFTS) {
                        double off =
                                pool.mouth().map(pod[0].position()::distanceTo).orElse(99.0);
                        expect(helper, off > TUNING.draw().least() - 2, "it lies down %.1f blocks from the pod", off);
                    }
                    if (coiled) {
                        pilot[0].setInput(Inputs.SPRINT);
                    } else if (timesTold(pilot[0], "undertow_circles") > heard[0]) {
                        // Their own charges dug the pod in: the line says to come out.
                        pilot[0].setInput(Inputs.FORWARD_JUMP);
                    } else {
                        pilot[0].releaseInput();
                    }
                    if (pool.mouth().isPresent()) {
                        heard[0] = timesTold(pilot[0], "undertow_circles");
                    }
                    int charges = others.applyAsInt(pool, pod[0]);
                    float hull = pod[0].hull() / pod[0].maxHull();
                    expect(helper, hull > 0, "%s should live through it, it is %s down", who, record(pool, charter[0]));
                    expect(helper, pool.ticks() < LONG_FIGHT, "%s should be done, %s", who, record(pool, charter[0]));
                    if (record(pool, charter[0]).isBeaten()) {
                        LOGGER.info(
                                "[undertow] {} drove it down in {} s, coiled {} times, {} charges, {}% of the hull left, hid {} times",
                                who, pool.ticks() / 20, coils[0], charges, Math.round(hull * 100), heard[0]);
                        pool.succeed();
                    }
                });
    }
}
