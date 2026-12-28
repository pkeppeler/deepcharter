package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * What {@link ArrivalLines} says of a wreck locator, for a test: every kit of today has the same one. And of a layer's
 * rock, for the first player, whose chat a test cannot read as it reads a mock's.
 */
public final class TestArrivalLines {
    private TestArrivalLines() {}

    public static Optional<Component> rock(StartData.Started started, PodEntity pod) {
        return ArrivalLines.rock(started, pod);
    }

    public static Optional<Component> finder(int tier) {
        return ArrivalLines.finder(tier);
    }
}
