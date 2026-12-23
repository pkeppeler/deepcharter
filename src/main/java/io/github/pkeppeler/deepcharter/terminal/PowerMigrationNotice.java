package io.github.pkeppeler.deepcharter.terminal;

import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

/**
 * Tells a world that had terminal repairs what became of them (#2198): each player hears it once in chat, at their
 * next login, however many server runs later (#2217). One who has never played in this world has no repairs and hears
 * nothing. {@link TownPower} keeps who has heard.
 */
public final class PowerMigrationNotice {
    private PowerMigrationNotice() {}

    static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> tell(handler.getPlayer()));
    }

    /** Tells {@code player} of the change, if the world's data was just migrated and they have not been told. */
    // test-seam: TownPowerTest tells a mock player
    public static void tell(ServerPlayer player) {
        TownPower power = TownPower.get(player.level().getServer());
        if (!power.isReadable()) {
            return;
        }
        Optional<Boolean> powered = power.migratedPowered();
        // Noted as told either way: one who has never played here gets no notice at a later login either.
        if (powered.isPresent()
                && power.noteTold(player.getUUID())
                && player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) > 0) {
            player.sendSystemMessage(Component.translatable(
                    powered.get()
                            ? "message.deepcharter.power_notice.powered"
                            : "message.deepcharter.power_notice.dark"));
        }
    }
}
