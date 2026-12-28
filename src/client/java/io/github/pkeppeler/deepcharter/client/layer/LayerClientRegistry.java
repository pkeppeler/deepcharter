package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.layer.BreachPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class LayerClientRegistry {
    private LayerClientRegistry() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(
                BreachPayload.TYPE,
                (payload, context) ->
                        BreachEffects.begin(payload.fades() || (payload.swapped() && SeamClient.takeSwapFailure())));
        ClientTickEvents.END_CLIENT_TICK.register(client -> BreachEffects.tick());
        ClientDisconnect.onLeave("breach effects", () -> BreachEffects.reset());
        BreachHud.init();
        BlockReadoutHud.init();
        BreachVoidCover.init();
        SeamClient.init();
        WaterMotes.init();
        HandBreakClient.init();
        LayerSky.init();
        RockTints.init();
        ColumnFacesModel.init();
        ZoneLookModel.init();
    }
}
