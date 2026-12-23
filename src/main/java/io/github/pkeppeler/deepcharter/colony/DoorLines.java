package io.github.pkeppeler.deepcharter.colony;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The line a shut building's door and breaker say to the player at them. A feature that knows more than {@link
 * Building#doorLineKey} about where that player stands with the fuse registers what to say instead.
 */
public final class DoorLines {
    private static final Map<Building, Function<ServerPlayer, String>> KEYS = new EnumMap<>(Building.class);

    private DoorLines() {}

    /** {@code key} gives the lang key of {@code building}'s line for a player. Call once for each building. */
    // const-param: each later building that knows where its player stands registers its own line
    public static void register(Building building, Function<ServerPlayer, String> key) {
        if (KEYS.put(building, key) != null) {
            throw new IllegalStateException("two door lines for " + building);
        }
    }

    static Component of(ServerPlayer player, Building building) {
        Function<ServerPlayer, String> key = KEYS.get(building);
        return Component.translatable(key == null ? building.doorLineKey() : key.apply(player));
    }
}
