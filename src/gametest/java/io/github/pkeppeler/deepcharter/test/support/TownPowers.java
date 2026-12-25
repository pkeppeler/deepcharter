package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.jspecify.annotations.Nullable;

/**
 * The town with its power on, for tests that need a working terminal: the state a world is in once the fuse is in and
 * the lighting is over. It fires no event, so nothing that listens for the fuse going in runs.
 */
public final class TownPowers {
    private static final Identifier BEFORE =
            Identifier.fromNamespaceAndPath("deepcharter-test", "before_powered_listeners");
    private static final Identifier AFTER =
            Identifier.fromNamespaceAndPath("deepcharter-test", "after_powered_listeners");

    private static int armedUntil = -1;
    private static @Nullable TownPower worlds;

    static {
        Event<ServerTickEvents.EndTick> endTick = ServerTickEvents.END_SERVER_TICK;
        endTick.addPhaseOrdering(BEFORE, Event.DEFAULT_PHASE);
        endTick.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER);
        endTick.register(BEFORE, server -> {
            if (server.getTickCount() < armedUntil) {
                worlds = TownPower.get(server);
                // world-data: listener-phase swap
                server.getDataStorage().set(TownPower.TYPE, on());
            }
        });
        endTick.register(AFTER, server -> {
            if (worlds != null) {
                // world-data: listener-phase swap
                server.getDataStorage().set(TownPower.TYPE, worlds);
                worlds = null;
            }
        });
    }

    private TownPowers() {}

    /** A new powered state, for {@link WorldData#with}. */
    public static TownPower on() {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", TownPower.VERSION);
        saved.putBoolean("powered", true);
        return TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    /**
     * For the next {@code ticks} server ticks, powers the town for the mod's own end-of-tick listeners and nobody else:
     * the swap goes in just before them and comes out just after, on the one tick, as {@link WorldDataGuard} asks. For
     * a test that needs a listener to see a powered town over many ticks, in a batch of its own. Zero ends it.
     */
    public static void forListeners(MinecraftServer server, int ticks) {
        armedUntil = server.getTickCount() + ticks;
    }

    /** A new state with every building awake, as once all their fuses are in, for {@link WorldData#with}. */
    public static BuildingPower everyBuildingAwake() {
        BuildingPower awake = new BuildingPower();
        for (Building building : Building.values()) {
            // Long ago, so that its shutter has rolled and its lamps have run even in a world a few ticks old.
            awake.wake(building, -1_000_000);
        }
        return awake;
    }

    /** Opens every building, as once their fuses are in, in a world of a client test or an evidence scenario. */
    public static void openBuildings(MinecraftServer server) {
        // world-data: a client test's or evidence scenario's own world keeps its buildings open
        server.getDataStorage().set(BuildingPower.TYPE, everyBuildingAwake());
    }

    /**
     * The town as a crew has it with every fuse in: powered, every building open, its shutters and lamps drawn. For a
     * terminal inside a building, in a client test or an evidence scenario; {@link #switchOn} serves the others.
     */
    public static void wakeTown(MinecraftServer server) {
        switchOn(server);
        openBuildings(server);
        TownLights.draw(server, TownPower.get(server));
    }

    /** Powers the world's town until it is replaced, for a world of a client test or an evidence scenario. */
    public static void switchOn(MinecraftServer server) {
        // world-data: a client test's or evidence scenario's own world keeps its power on
        server.getDataStorage().set(TownPower.TYPE, on());
    }
}
