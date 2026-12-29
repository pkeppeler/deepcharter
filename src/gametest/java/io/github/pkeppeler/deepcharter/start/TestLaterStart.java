package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The shaft and the fitting out of {@link LaterStart}, for a test with no started world. */
public final class TestLaterStart {
    private TestLaterStart() {}

    public static void pave(ServerLevel level, BlockPos mouth, int width) {
        StageShaft.pave(level, new StageShaft.Step.Rim(mouth, width));
    }

    /** The lowest row of air of {@code stage}'s way down, which the later start records as the crew's deepest. */
    public static int foot(ServerLevel level, Stage stage) {
        return StageShaft.foot(level, stage);
    }

    /** How far a pod falls down {@code stage}'s shaft from a mouth at {@code mouth}. */
    public static int drop(ServerLevel level, Stage stage, BlockPos mouth) {
        return StageShaft.drop(level, stage, mouth);
    }

    /** Puts {@code rig} on {@code pod}, which is registered to {@code charter}, whole and with one full tank. */
    public static void fit(ServerLevel level, PodEntity pod, StageKits.Rig rig, CharterId charter) {
        LaterStart.fit(level.getServer(), pod, rig, charter);
    }
}
