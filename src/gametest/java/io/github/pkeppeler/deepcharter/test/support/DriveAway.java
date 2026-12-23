package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;

/** A server GameTest's proof that a pod is no longer stuck: its pilot holds W and it moves off on its own power. */
public final class DriveAway {
    private static final int TICKS = 40;

    private DriveAway() {}

    /**
     * Call from the test method. Once {@code pod} answers one, seats {@code pilot} in it and drives forward; after
     * two seconds it must be powered, have moved and have burned fuel, and then {@code done} runs.
     */
    public static void expect(
            GameTestHelper helper, Supplier<Optional<PodEntity>> pod, Supplier<MockPlayer> pilot, Runnable done) {
        Vec3[] from = new Vec3[1];
        float[] fuel = {0f};
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            Optional<PodEntity> staged = pod.get();
            if (staged.isEmpty() || ticks[0] > TICKS) {
                return;
            }
            PodEntity driven = staged.get();
            if (ticks[0]++ == 0) {
                Failures.expect(helper, pilot.get().player().startRiding(driven), "the pilot mounts");
                from[0] = driven.position();
                fuel[0] = driven.fuel();
            }
            pilot.get().setInput(Inputs.FORWARD);
            if (ticks[0] > TICKS) {
                pilot.get().releaseInput();
                Failures.expect(
                        helper,
                        PodEvents.isPowered(driven)
                                && driven.position().subtract(from[0]).horizontalDistance() > 1
                                && driven.fuel() < fuel[0],
                        "the pod drives away: powered %s, moved %s, fuel %s from %s",
                        PodEvents.isPowered(driven),
                        driven.position().subtract(from[0]).horizontalDistance(),
                        driven.fuel(),
                        fuel[0]);
                done.run();
            }
        });
    }
}
