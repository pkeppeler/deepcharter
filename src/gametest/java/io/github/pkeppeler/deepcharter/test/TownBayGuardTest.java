package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.deposit;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.expectDone;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownBayEnvironments;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for {@code TownBayGuard} (#2611). A {@code required = false} subject takes a place of the town's bay
 * in one of the ways a test can, and the guard fails it; the test beside it in the batch reads how.
 */
public class TownBayGuardTest {
    private static final String ENVIRONMENT = "deepcharter-test:town_bay_guard";

    /** Ticks a test goes on after it has acted: the guard looks at the end of each. */
    private static final int LOOKS = 3;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 40;

    private static final AtomicReference<@Nullable GameTestInfo> ADDED = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> BOUGHT = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> ISSUED = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> LEFT = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> FAILED = new AtomicReference<>();
    private static final AtomicReference<@Nullable UUID> LEFT_POD = new AtomicReference<>();
    private static final AtomicReference<@Nullable UUID> FAILED_POD = new AtomicReference<>();

    /** Runs {@code act} once the bay's ground ticks, and {@code then} {@link #LOOKS} ticks later. */
    private static void inTown(GameTestHelper helper, Runnable act, Runnable then) {
        boolean[] ready = {false};
        long[] acted = {-1};
        FarChunks.awaitEntityTicking(helper, server(helper).overworld(), hangarAnchor(helper), () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (ready[0] && acted[0] < 0) {
                acted[0] = helper.getTick();
                act.run();
            } else if (acted[0] >= 0 && helper.getTick() == acted[0] + LOOKS) {
                then.run();
            }
        });
    }

    /** Adds a Mole of nobody's on a free place of the bay. */
    private static PodEntity park(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        Vec3 slot = Hangar.freeSlot(level, hangarAnchor(helper), Chassis.MOLE)
                .orElseThrow(() -> failure(helper, "the bay has no free place"));
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(slot);
        level.addFreshEntity(pod);
        expect(helper, Hangar.inBay(server(helper), pod), "the pod at %s should stand in the bay", slot);
        return pod;
    }

    /** Two hires in town: in a world where nobody has founded yet, the first is issued the derelict, not a new Mole. */
    private static void twoHiresInTown(GameTestHelper helper) {
        for (String name : List.of("Guard Hire One", "Guard Hire Two")) {
            MockPlayer hire = MockPlayers.join(helper, name);
            TestCharters.found(helper, server(helper), hire.player());
            stand(helper, hire, hangarAnchor(helper));
        }
    }

    private static Runnable notFailed(GameTestHelper helper) {
        return () -> {
            throw failure(helper, "the guard let the test keep a pod in the bay");
        };
    }

    /** Waits until {@code subject} is done and was failed with a message that holds each of {@code parts}. */
    private static String expectFailed(
            GameTestHelper helper, AtomicReference<@Nullable GameTestInfo> subject, List<String> parts) {
        GameTestInfo info = subject.get();
        GameTestException error = info == null || !info.isDone() ? null : info.getError();
        String message = error == null ? "nothing" : error.getDescription().getString();
        for (String part : parts) {
            expect(helper, message.contains(part), "the subject's failure should say \"%s\": %s", part, message);
        }
        return message;
    }

    /** Fails by design. {@link #aPodAddedToTheBayFailsItsTest} reads it. */
    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS, required = false)
    public void subjectAddsAPod(GameTestHelper helper) {
        ADDED.set(MockPlayers.testInfo(helper));
        inTown(helper, () -> park(helper), notFailed(helper));
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS)
    public void aPodAddedToTheBayFailsItsTest(GameTestHelper helper) {
        helper.succeedWhen(() -> expectFailed(
                helper,
                ADDED,
                List.of(
                        "subject_adds_apod keeps a pod",
                        "past its tick",
                        ENVIRONMENT,
                        "mole with no serial",
                        "owner: nobody",
                        "SharedEnvironments.TOWN_BAY")));
    }

    /** Fails by design. {@link #aPodBoughtIntoTheBayFailsItsTest} reads it. */
    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS, required = false)
    public void subjectBuysATug(GameTestHelper helper) {
        BOUGHT.set(MockPlayers.testInfo(helper));
        inTown(
                helper,
                () -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer buyer = member(helper, "Guard Buyer");
                    deposit(helper, buyer, HangarTuning.DEFAULT.tugPrice());
                    expectDone(
                            helper,
                            act(buyer.player(), console(helper, buyer), HangarTerminal.BUY_TUG),
                            "buying a tug");
                }),
                notFailed(helper));
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS)
    public void aPodBoughtIntoTheBayFailsItsTest(GameTestHelper helper) {
        helper.succeedWhen(() -> {
            String message = expectFailed(
                    helper, BOUGHT, List.of("subject_buys_atug keeps a pod", ": tug ", "owner: Guard Buyer"));
            expect(helper, !message.contains("did not ask"), "the test bought this one itself: %s", message);
        });
    }

    /** Fails by design. {@link #aMoleIssuedIntoTheBayFailsTheTestOfTheHire} reads it. */
    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS, required = false)
    public void subjectFoundsInTown(GameTestHelper helper) {
        ISSUED.set(MockPlayers.testInfo(helper));
        inTown(helper, () -> twoHiresInTown(helper), notFailed(helper));
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS)
    public void aMoleIssuedIntoTheBayFailsTheTestOfTheHire(GameTestHelper helper) {
        helper.succeedWhen(() -> expectFailed(
                helper,
                ISSUED,
                List.of(
                        "subject_founds_in_town keeps a pod",
                        ": mole ",
                        "The test did not ask for this one: the hangar issued it to Guard Hire ",
                        "founding",
                        "MockPlayers.backToStructure(helper)")));
    }

    /** The guard looks at the end of the tick, so a place freed in the tick that took it is nobody's concern. */
    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS)
    public void aPodPlacedAndFreedInOneTickIsLeftAlone(GameTestHelper helper) {
        inTown(helper, () -> park(helper).discard(), helper::succeed);
    }

    /** A finished test's players leave before the hangar hands out its Moles, so its hires are issued none. */
    @GameTest(environment = ENVIRONMENT, maxTicks = MAX_TICKS)
    public void aHireOfAFinishedTestIsIssuedNoMole(GameTestHelper helper) {
        inTown(
                helper,
                () -> {
                    twoHiresInTown(helper);
                    helper.succeed();
                },
                () -> {});
    }

    /**
     * Fails by design, in an environment that may keep a pod: it keeps one for a few ticks and leaves it. {@link
     * #aPodLeftBehindFailsItsTestInAnAllowedEnvironment} reads it.
     */
    @GameTest(environment = TownBayEnvironments.GUARD, maxTicks = MAX_TICKS, required = false)
    public void subjectLeavesAPod(GameTestHelper helper) {
        LEFT.set(MockPlayers.testInfo(helper));
        inTown(helper, () -> LEFT_POD.set(park(helper).getUUID()), helper::succeed);
    }

    /** The one it left is taken away, so no later test finds the place taken. */
    @GameTest(environment = TownBayEnvironments.GUARD, maxTicks = MAX_TICKS)
    public void aPodLeftBehindFailsItsTestInAnAllowedEnvironment(GameTestHelper helper) {
        helper.succeedWhen(() -> {
            expectFailed(
                    helper,
                    LEFT,
                    List.of("subject_leaves_apod has finished and left a pod", "TestCleanups.onFinish(helper"));
            expectGone(helper, LEFT_POD);
        });
    }

    /** Fails by design, by itself, and leaves a pod. {@link #aFailedTestKeepsItsOwnFailure} reads it. */
    @GameTest(environment = TownBayEnvironments.GUARD, maxTicks = MAX_TICKS, required = false)
    public void subjectFailsAndLeavesAPod(GameTestHelper helper) {
        FAILED.set(MockPlayers.testInfo(helper));
        inTown(helper, () -> FAILED_POD.set(park(helper).getUUID()), () -> {
            throw failure(helper, "a failure of its own");
        });
    }

    @GameTest(environment = TownBayEnvironments.GUARD, maxTicks = MAX_TICKS)
    public void aFailedTestKeepsItsOwnFailure(GameTestHelper helper) {
        helper.succeedWhen(() -> {
            expectGone(helper, FAILED_POD);
            expectFailed(helper, FAILED, List.of("a failure of its own"));
        });
    }

    private static void expectGone(GameTestHelper helper, AtomicReference<@Nullable UUID> pod) {
        UUID id = pod.get();
        expect(
                helper,
                id != null && server(helper).overworld().getEntity(id) == null,
                "the pod left behind should be taken away");
    }
}
