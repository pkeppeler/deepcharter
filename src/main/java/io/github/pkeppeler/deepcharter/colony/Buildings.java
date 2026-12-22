package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import java.util.Arrays;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server-side rule of the town's buildings (#2205, ADR 0210): each {@link Building} is shut until its fuse is in
 * its breaker, which wakes it once per world, for every charter. Call everything on the server thread. None of it
 * throws on unreadable saved data: a building then reads as shut.
 */
public final class Buildings {
    private Buildings() {}

    /** Before {@link TownLights#init}, whose first drawing reads what this meets. */
    static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(Buildings::meet);
    }

    private static void meet(MinecraftServer server) {
        BuildingPower buildings = BuildingPower.get(server);
        TownPower town = TownPower.get(server);
        if (buildings.isReadable() && town.isReadable()) {
            buildings.meet(town.powered());
        }
    }

    public static boolean isReadable(MinecraftServer server) {
        return BuildingPower.get(server).isReadable();
    }

    /** True once {@code building}'s fuse is in. */
    public static boolean isAwake(MinecraftServer server, Building building) {
        BuildingPower buildings = BuildingPower.get(server);
        return buildings.isReadable() && buildings.awake(building);
    }

    /** False for a terminal that stands in a building that is still shut. */
    public static boolean serves(MinecraftServer server, TerminalType type) {
        return Arrays.stream(Building.values())
                .filter(building -> building.terminal().filter(type::equals).isPresent())
                .allMatch(building -> isAwake(server, building));
    }

    /**
     * Wakes {@code building} as {@code player} putting its fuse in. False, changing nothing, when it is awake already,
     * the town has no power, or the saved data is unreadable. The fuse is the caller's to use up.
     */
    public static boolean wake(ServerPlayer player, Building building) {
        MinecraftServer server = player.level().getServer();
        TownPower town = TownPower.get(server);
        BuildingPower buildings = BuildingPower.get(server);
        if (!town.isReadable()
                || !town.powered()
                || !buildings.isReadable()
                || !buildings.wake(building, server.overworld().getGameTime())) {
            return false;
        }
        BuildingEvents.WOKE.invoker().onWoke(server, building, player);
        return true;
    }
}
