package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** The shaft and the fitting out of {@link LaterStart}, for a test with no started world. */
public final class TestLaterStart {
    private TestLaterStart() {}

    /** The record of a late start whose crew has its Badger already. */
    public static StartData badgerHandedOut() {
        StartData data = new StartData();
        data.begin(Stage.LAYER_4, 1);
        data.setBadger();
        return data;
    }

    public static void pave(ServerLevel level, BlockPos mouth, int width) {
        StageShaft.pave(level, new StageShaft.Step.Rim(mouth, width));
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
