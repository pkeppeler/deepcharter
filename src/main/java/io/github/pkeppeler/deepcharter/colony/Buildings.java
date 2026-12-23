package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.terminal.TerminalActivity;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import java.util.Arrays;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.network.chat.Component;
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

    /** What a server start does: see {@link BuildingPower#meet}. */
    // test-seam: BuildingTest meets a lit and a dark town on data it has swapped in
    public static void meet(MinecraftServer server) {
        BuildingPower buildings = BuildingPower.get(server);
        TownPower town = TownPower.get(server);
        if (buildings.isReadable() && town.isReadable()) {
            buildings.meet(town.powered());
            // A terminal whose chunk loaded before this was drawn as shut.
            TerminalActivity.syncLoaded();
        }
    }

    public static boolean isReadable(MinecraftServer server) {
        return BuildingPower.get(server).isReadable();
    }

    /**
     * Whether this world's colony was built with {@code building}. One built before the building existed never gets it:
     * no breaker, shutter, lamps or terminal, no fuse, and nothing that sends a player there. False before the colony
     * is built and when its data cannot be read. Never throws.
     */
    public static boolean stands(MinecraftServer server, Building building) {
        return Colony.placed(server)
                .filter(colony -> colony.buildings().contains(building.id()))
                .isPresent();
    }

    /**
     * True once {@code building}'s fuse is in. A building that does not stand, whose trade was open before it had a
     * door ({@link Building#openBefore}), is awake as long as the town has power: what worked goes on working.
     */
    public static boolean isAwake(MinecraftServer server, Building building) {
        if (!stands(server, building)) {
            TownPower town = TownPower.get(server);
            return building.openBefore() && town.isReadable() && town.powered();
        }
        BuildingPower buildings = BuildingPower.get(server);
        return buildings.isReadable() && buildings.awake(building);
    }

    /** False for a terminal that stands in a building, when the buildings' data cannot be read. */
    public static boolean readableFor(MinecraftServer server, TerminalType type) {
        return of(type).isEmpty() || isReadable(server);
    }

    /** The building {@code type} stands in, if it stands in one. */
    public static Optional<Building> of(TerminalType type) {
        return Arrays.stream(Building.values())
                .filter(building -> building.terminal().filter(type::equals).isPresent())
                .findFirst();
    }

    /**
     * What a shut building's door and breaker say to {@code player}: that the town has no power yet, that their fuse
     * goes in here, or what it needs and where that is. A fuse the dig gives once is sold after it has turned up.
     */
    // test-seam: BuildingTest reads which line a player is told
    public static Component doorLine(ServerPlayer player, Building building) {
        TownPower town = TownPower.get(player.level().getServer());
        if (town.isReadable() && !town.powered()) {
            return Component.translatable("message.deepcharter.power.town_dark");
        }
        if (player.getInventory().contains(stack -> stack.is(building.fuse()))) {
            return Component.translatable(building.carriedLineKey());
        }
        boolean sold = FuseFinds.where(building).isPresent()
                && FuseFinds.get(player.level().getServer()).turnedUp(building);
        return Component.translatable(sold ? building.soldLineKey() : building.doorLineKey());
    }

    /** False for a terminal that stands in a building that is still shut. */
    public static boolean serves(MinecraftServer server, TerminalType type) {
        return of(type).map(building -> isAwake(server, building)).orElse(true);
    }

    /**
     * Wakes {@code building} as {@code player} putting its fuse in. False, changing nothing, when it is awake already,
     * the town has no power, or the saved data is unreadable. The fuse is the caller's to use up.
     */
    public static boolean wake(ServerPlayer player, Building building) {
        MinecraftServer server = player.level().getServer();
        TownPower town = TownPower.get(server);
        BuildingPower buildings = BuildingPower.get(server);
        if (!stands(server, building)
                || !town.isReadable()
                || !town.powered()
                || !buildings.isReadable()
                || !buildings.wake(building, server.overworld().getGameTime())) {
            return false;
        }
        BuildingEvents.WOKE.invoker().onWoke(server, building, player);
        return true;
    }
}
