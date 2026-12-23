package io.github.pkeppeler.deepcharter.records;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/** Server entry point for the charters' records, called from DeepCharter (#2207). */
public final class RecordsInit {
    private RecordsInit() {}

    public static void init() {
        RecordsTerminal.register();
        TerminalFeatures.register(
                RecordsTerminal.TYPE,
                RecordsView.STREAM_CODEC,
                (server, player, charter, pos) -> Records.view(server, charter.map(Charter::id)));
        ServerLifecycleEvents.SERVER_STARTED.register(Records::begin);
        HangarEvents.RESTORED.register((server, player, wreck) -> Charters.readableCharterOf(server, player.getUUID())
                .ifPresent(charter -> Records.salvaged(server, charter.id())));
    }
}
