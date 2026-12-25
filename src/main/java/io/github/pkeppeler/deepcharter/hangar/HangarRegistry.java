package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.TicketType;

/** Registers the hangar console and the derelict Mole's wiring. */
public final class HangarRegistry {
    /**
     * Loads the chunk of a lost wreck ({@link WriteOff}) for half a minute from when the chunk is loaded. Its entities
     * are read from disk after that, on a thread of their own, so vanilla's two seconds may be too few on a busy start.
     */
    static final TicketType WRECK_LOOK = Registry.register(
            BuiltInRegistries.TICKET_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_look"),
            new TicketType(
                    600, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE));

    private HangarRegistry() {}

    public static void register() {
        HangarTerminal.register();
        Hangar.register();
    }
}
