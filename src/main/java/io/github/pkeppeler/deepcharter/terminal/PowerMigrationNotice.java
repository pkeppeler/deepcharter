package io.github.pkeppeler.deepcharter.terminal;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tells a world that had terminal repairs what became of them (#2198): each player who joins hears it once in chat, in
 * the server run that loaded the old data. Nothing is saved.
 */
public final class PowerMigrationNotice {
    private static final Set<UUID> TOLD = new HashSet<>();

    private PowerMigrationNotice() {}

    static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> tell(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> TOLD.clear());
    }

    /** Tells {@code player} of the change, if the world's data was just migrated and they have not been told. */
    // test-seam: TownPowerTest tells a mock player
    public static void tell(ServerPlayer player) {
        TownPower power = TownPower.get(player.level().getServer());
        if (!power.isReadable()) {
            return;
        }
        Optional<Boolean> powered = power.migratedPowered();
        if (powered.isPresent() && TOLD.add(player.getUUID())) {
            player.sendSystemMessage(Component.translatable(
                    powered.get()
                            ? "message.deepcharter.power_notice.powered"
                            : "message.deepcharter.power_notice.dark"));
        }
    }
}
