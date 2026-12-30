package io.github.pkeppeler.deepcharter.wreck;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Lets a test let the time pass for which a player's objective line keeps what they read ({@link SiphonChalk}). */
public final class ChalkProbe {
    private ChalkProbe() {}

    public static void read(ServerPlayer player, BlockPos pipe) {
        SiphonChalk.note(player, pipe);
    }

    public static void age(ServerPlayer player, int ticks) {
        SiphonChalk.age(player, ticks);
    }
}
