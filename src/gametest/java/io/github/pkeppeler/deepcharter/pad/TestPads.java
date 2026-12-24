package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** What the pads decide, asked without a trip. */
public final class TestPads {
    private TestPads() {}

    /** Where {@code traveller} would arrive in {@code hall} with its plate at {@code plate}. */
    public static Optional<Vec3> arrival(ServerLevel level, Entity traveller, BlockPos plate, Outpost hall) {
        return PadLanding.inHall(level, traveller, plate, hall);
    }

    /** True when {@code player} may set a plate at {@code pos}. */
    public static boolean maySet(ServerPlayer player, BlockPos pos) {
        return PadPlates.refusal(player, pos).isEmpty();
    }
}
