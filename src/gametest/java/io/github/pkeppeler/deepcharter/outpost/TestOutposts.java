package io.github.pkeppeler.deepcharter.outpost;

import net.minecraft.server.MinecraftServer;

/** Puts an outpost on the world's record without its kit, for a hall that a test lays itself. */
public final class TestOutposts {
    private TestOutposts() {}

    public static void record(MinecraftServer server, OutpostData.Outpost outpost) {
        OutpostData.get(server).add(outpost);
    }
}
