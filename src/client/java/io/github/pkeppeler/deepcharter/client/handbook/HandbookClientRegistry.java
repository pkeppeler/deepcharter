package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeUnlocks;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.handbook.HandbookSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.NotesSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.ObjectivePayload;
import io.github.pkeppeler.deepcharter.handbook.OpenNotePayload;
import io.github.pkeppeler.deepcharter.handbook.PencilSyncPayload;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.resources.Identifier;

/** Receives the handbook, Notes, pencil path and recipe unlock syncs; forgets them when the client leaves a world. */
public final class HandbookClientRegistry {
    private HandbookClientRegistry() {}

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(HandbookSyncPayload.TYPE, (payload, context) -> {
            ClientHandbook.setRevision(payload.revision());
            List<Identifier> finished = List.copyOf(ClientHandbook.set(payload.completed()));
            StepToast.show(context.client(), finished);
        });
        ClientPlayNetworking.registerGlobalReceiver(
                ObjectivePayload.TYPE, (payload, context) -> ObjectiveHud.set(payload.line()));
        ClientPlayNetworking.registerGlobalReceiver(
                NotesSyncPayload.TYPE, (payload, context) -> ClientNotes.set(payload.found()));
        ClientPlayNetworking.registerGlobalReceiver(
                PencilSyncPayload.TYPE, (payload, context) -> ClientPencil.set(payload.completed()));
        ClientPlayNetworking.registerGlobalReceiver(
                RecipeUnlocksPayload.TYPE, (payload, context) -> RecipeUnlocks.set(payload));
        ClientPlayNetworking.registerGlobalReceiver(
                OpenNotePayload.TYPE,
                (payload, context) -> HandbookScreen.openNoteFromWorld(context.client(), payload.note()));
        ClientDisconnect.onLeave("handbook", () -> {
            ClientHandbook.forget();
            ObjectiveHud.forget();
            HandbookMemory.forgetSession();
            ClientNotes.set(List.of());
            ClientPencil.set(List.of());
            RecipeUnlocks.forget();
        });
        MoleRadio.register();
        MoleLamp.register();
        HandbookKeys.register();
        CatalogueScreens.register();
    }
}
