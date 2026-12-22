package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.terminal.TownPower;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;

/**
 * The town with its power on, for tests that need a working terminal: the state a world is in once the fuse is in and
 * the lighting is over. It fires no event, so nothing that listens for the fuse going in runs.
 */
public final class TownPowers {
    private TownPowers() {}

    /** A new powered state, for {@link WorldData#with}. */
    public static TownPower on() {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", TownPower.VERSION);
        saved.putBoolean("powered", true);
        return TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    /** Powers the world's town until it is replaced, for a world of a client test or an evidence scenario. */
    public static void switchOn(MinecraftServer server) {
        // world-data: a client test's or evidence scenario's own world keeps its power on
        server.getDataStorage().set(TownPower.TYPE, on());
    }
}
