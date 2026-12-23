package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import net.minecraft.server.MinecraftServer;

/** The Brickworks (#2206) for a test: its ore processor services are off until it is awake. */
public final class Brickworks {
    private Brickworks() {}

    /** A record with the Brickworks awake, to swap in for one tick. */
    public static BuildingPower awakeRecord() {
        BuildingPower buildings = new BuildingPower();
        buildings.wake(Building.BRICKWORKS, 0L);
        return buildings;
    }

    /** Wakes it in the world's own record, for a client test or an evidence scenario with a world to itself. */
    public static void wake(MinecraftServer server) {
        BuildingPower.get(server).wake(Building.BRICKWORKS, server.overworld().getGameTime());
    }
}
