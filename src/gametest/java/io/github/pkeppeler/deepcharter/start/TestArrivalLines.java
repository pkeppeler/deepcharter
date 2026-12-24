package io.github.pkeppeler.deepcharter.start;

import java.util.Optional;
import net.minecraft.network.chat.Component;

/** What {@link ArrivalLines} says of a wreck locator, for a test: every kit of today has the same one. */
public final class TestArrivalLines {
    private TestArrivalLines() {}

    public static Optional<Component> finder(int tier) {
        return ArrivalLines.finder(tier);
    }
}
