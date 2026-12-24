package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.scanner.explored.CrewPlacesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewPlacesPayload.Place;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Where the player's crewmates are, as the server says while the crew map is open (#2290). Client thread only. */
final class ClientCrew {
    private static List<Place> places = List.of();

    private ClientCrew() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(
                CrewPlacesPayload.TYPE, (payload, context) -> places = payload.places());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> forget());
    }

    static List<Place> places() {
        return places;
    }

    /** The view is closed: the server sends them anew when it opens, as they will have moved. */
    static void forget() {
        places = List.of();
    }
}
