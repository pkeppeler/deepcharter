package io.github.pkeppeler.deepcharter.client.colony;

import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetsSyncPayload;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * What the server last said this player's charter's find sets pay that the client draws (#1878): the layer 1 set's
 * scanner perk and the first colony's vault. Forgotten on disconnect. Read and written on the client thread.
 */
public final class ClientFindSets {
    private static FindSetsSyncPayload last = FindSetsSyncPayload.NONE;

    private ClientFindSets() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(FindSetsSyncPayload.TYPE, (payload, context) -> last = payload);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> last = FindSetsSyncPayload.NONE);
    }

    /** What the scanner adds in {@code level}: the perk, and the vault when it is in this level. */
    public static ScanSlice.FindReach reach(ClientLevel level) {
        FindSetsSyncPayload now = last;
        if (now.equals(FindSetsSyncPayload.NONE)) {
            return ScanSlice.FindReach.NONE;
        }
        return new ScanSlice.FindReach(
                now.complete().contains(FindKind.CLAIM_TOOLS) ? FindSetTuning.DEFAULT.perkRangeFactor() : 0,
                now.vault()
                        .filter(vault -> vault.dimension().equals(level.dimension()))
                        .map(vault -> vault.pos()));
    }
}
