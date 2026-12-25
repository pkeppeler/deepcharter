package io.github.pkeppeler.deepcharter.client.charter;

import io.github.pkeppeler.deepcharter.charter.CharterSyncPayload;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Receives the charter sync, and forgets the charter when the client leaves a world. */
public final class CharterClientRegistry {
    private CharterClientRegistry() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(
                CharterSyncPayload.TYPE, (payload, context) -> ClientCharter.set(payload.charter()));
        ClientDisconnect.onLeave("charter", () -> ClientCharter.set(Optional.empty()));
    }
}
