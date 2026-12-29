package io.github.pkeppeler.deepcharter.pod;

import java.util.OptionalInt;
import net.minecraft.core.BlockPos;

/** What {@link PodLining#overACrew} answers for one cell, for a test that walks many crew depths and rows. */
public final class CrewCellsProbe {
    private CrewCellsProbe() {}

    public static OptionalInt keptFor(PodEntity pod, BlockPos cell) {
        return PodLining.overACrew(pod).apply(cell);
    }
}
