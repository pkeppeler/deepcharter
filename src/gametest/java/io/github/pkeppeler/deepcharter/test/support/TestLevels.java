package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** The lookup of a {@code deepcharter:<path>} dimension, such as the test data pack's {@code campaign_sample}, by its path. */
public final class TestLevels {
    private TestLevels() {}

    /** The level key of {@code deepcharter:<path>}. */
    public static ResourceKey<Level> key(String path) {
        return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("deepcharter", path));
    }

    /** The server's level {@code deepcharter:<path>}; fails when the server has none. */
    public static ServerLevel deepcharter(MinecraftServer server, String path) {
        return ClientLight.serverLevel(server, key(path));
    }
}
