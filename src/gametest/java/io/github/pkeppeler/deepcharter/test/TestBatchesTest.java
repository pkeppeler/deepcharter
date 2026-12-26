package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestBatches;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** Server GameTests for {@code GameTestBatchFactoryMixin} (#1026). */
public class TestBatchesTest {
    /** What {@link GameTest#environment} defaults to: the shared batch. */
    private static final String DEFAULT_ENVIRONMENT = "minecraft:default";

    /**
     * No batch the runner made holds more tests than the cap of its environment. Without the mixin (dropped from the config, its
     * target gone, its value ignored) a batch holds vanilla's 50 and the heap peak is not the one {@code gameTestHeap} was measured
     * with. A run of a few tests makes no big batch, so this proves the cap only in a run of more than the cap.
     */
    @GameTest
    public void noBatchHoldsMoreThanItsCap(GameTestHelper helper) {
        Map<String, Integer> largest = TestBatches.largest();
        // A literal: the loop below compares each batch with the cap itself, so it cannot see the cap go.
        expect(
                helper,
                TestBatches.limit(SharedEnvironments.TOWN_BAY) == 1,
                "a town-bay batch may hold %s tests, not 1",
                TestBatches.limit(SharedEnvironments.TOWN_BAY));
        expect(helper, !largest.isEmpty(), "the batching recorded no batch");
        largest.forEach((environment, size) -> expect(
                helper,
                size <= TestBatches.limit(environment),
                "a batch of %s holds %s tests, over its cap of %s",
                environment,
                size,
                TestBatches.limit(environment)));
        helper.succeed();
    }

    /**
     * Each {@code HangarForeignWreckTest} case is a batch of one, so no test beside it runs while its console acts:
     * each names an environment no other case of the class names, and no batch of either holds more than one test. A
     * shard that runs neither has no batch of their environments, which passes the second half.
     */
    @GameTest
    public void eachForeignWreckCaseIsABatchOfOne(GameTestHelper helper) {
        List<String> named = Arrays.stream(HangarForeignWreckTest.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(GameTest.class))
                .filter(Objects::nonNull)
                .map(GameTest::environment)
                .toList();
        expect(
                helper,
                named.size() > 1 && Set.copyOf(named).size() == named.size() && !named.contains(DEFAULT_ENVIRONMENT),
                "each HangarForeignWreckTest case names an environment of its own, named %s",
                named);
        Map<String, Integer> largest = TestBatches.largest();
        for (String environment : named) {
            int size = largest.getOrDefault(environment, 0);
            expect(helper, size <= 1, "a batch of %s holds %s tests, not one", environment, size);
        }
        helper.succeed();
    }
}
