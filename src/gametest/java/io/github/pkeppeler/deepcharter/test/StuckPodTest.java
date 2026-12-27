package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.act;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.charterOf;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.clearFloor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.console;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.foundTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.pod;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;

import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.DriveAway;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/**
 * A pod that ran dry and then got a full tank some other way than by pouring is not stuck (#2280): a restore on debt
 * fills the tank and clears the mark, and a pod saved full with the mark set loads without it.
 */
public class StuckPodTest {
    @GameTest(maxTicks = MAX_TICKS)
    public void aWreckThatRanDryAndIsRestoredOnDebtDrives(GameTestHelper helper) {
        PodEntity[] restored = new PodEntity[1];
        MockPlayer[] owner = new MockPlayer[1];
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer poor = member(helper, "Ran Dry");
                    var console = console(helper, poor);
                    PodEntity wreck =
                            pod(helper, Optional.of(charterOf(helper, poor).id()), false);
                    wreck.setFuel(0f);
                    wreck.setStranded(true);
                    wreck.damageHull(wreck.maxHull());
                    expectDone(helper, act(poor.player(), console, HangarTerminal.RESTORE_WRECK), "restoring on debt");
                    expect(helper, charterOf(helper, poor).debt() > 0, "the restore went on debt");
                    restored[0] = wreck;
                    owner[0] = poor;
                }));
        DriveAway.expect(helper, () -> Optional.ofNullable(restored[0]), () -> owner[0], () -> {
            clearFloor(helper);
            restored[0].discard();
            helper.succeed();
        });
    }

    @GameTest
    public void aPodSavedWithFuelAndTheStrandedMarkLoadsFree(GameTestHelper helper) {
        PodEntity loaded = saveAndLoad(helper, 3.25f);
        expect(
                helper,
                loaded.fuel() == 3.25f && !loaded.stranded() && PodEvents.isPowered(loaded),
                "a fuelled pod loads with its fuel and free of the mark: fuel %s, stranded %s",
                loaded.fuel(),
                loaded.stranded());
        helper.succeed();
    }

    @GameTest
    public void aPodSavedDryStaysStranded(GameTestHelper helper) {
        PodEntity loaded = saveAndLoad(helper, 0f);
        expect(helper, loaded.stranded(), "a dry pod loads stranded");
        helper.succeed();
    }

    /** A pod marked stranded with {@code fuel} in the tank, saved and loaded into a new one. */
    private static PodEntity saveAndLoad(GameTestHelper helper, float fuel) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setFuel(fuel);
        pod.setStranded(true);
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        PodEntity loaded = TestEntities.create(PodRegistry.POD, level);
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        return loaded;
    }
}
