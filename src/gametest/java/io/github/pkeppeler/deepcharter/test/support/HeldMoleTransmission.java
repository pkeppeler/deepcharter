package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Holds back the Mole's transmission. A player who founds a charter in town is issued a Mole at the end of that tick
 * (#2196), and T06 goes with it.
 */
public final class HeldMoleTransmission {
    private HeldMoleTransmission() {}

    /**
     * Records T06, the Mole's own transmission, as sent to {@code player}'s charter. For a test of what reaches the
     * screen or the log: the Mole is issued when the bay has loaded, so T06 would arrive at any point.
     */
    public static void moleTransmission(MinecraftServer server, ServerPlayer player) {
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        TransmissionData.get(server).fire(charter, TransmissionCatalog.require(Hangar.MOLE_TRANSMISSION));
    }
}
