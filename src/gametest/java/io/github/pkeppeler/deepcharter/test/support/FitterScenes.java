package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/** What a client test and a film of the fitter's seat (#713) both stage. */
public final class FitterScenes {
    private FitterScenes() {}

    public static void awaitSeat(ClientGameTestContext context, PodSeat seat) {
        ClientWait.until(
                context,
                "the client in the seat " + seat,
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, client.player).equals(Optional.of(seat)));
    }

    /** Lava in the ground along one side of {@code pod}, in the row under its feet, shut in by the rock. */
    public static void lavaBeside(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        for (int z = 0; z < foot.width(); z++) {
            BlockPos beside = new BlockPos(foot.lowX() - 1, foot.feetY() - 1, foot.lowZ() + z);
            pod.level().setBlockAndUpdate(beside, Blocks.LAVA.defaultBlockState());
        }
    }
}
