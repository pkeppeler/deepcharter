package io.github.pkeppeler.deepcharter.charter.terminal;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers the contract terminal, its payload, and the listeners that keep an open screen current. The charter events fire
 * for every route (the screen, the operator commands, another mod), so a Director's screen shows an application the moment it
 * is made, whoever made it.
 */
public final class ContractTerminalRegistry {
    private ContractTerminalRegistry() {}

    public static void register() {
        ContractTerminal.register();
        ContractStatePayload.register();
        TerminalEvents.OPENED.register((server, type, player, pos) -> {
            if (type == ContractTerminal.TYPE) {
                ContractTerminal.disarm(player.getUUID());
                ContractTerminal.refresh(server, player.getUUID());
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ContractTerminal.disarmAll());
        CharterEvents.FOUNDED.register((server, charter) -> {
            charter.director().ifPresent(director -> ContractTerminal.refresh(server, director));
            ContractTerminal.refreshUnaffiliated(server);
        });
        CharterEvents.WENT_DORMANT.register((server, charter) -> ContractTerminal.refreshUnaffiliated(server));
        CharterEvents.REVIVED.register((server, charter, director) -> {
            ContractTerminal.refresh(server, director);
            ContractTerminal.refreshUnaffiliated(server);
        });
        CharterEvents.APPLIED.register((server, charter, applicant) -> refreshAround(server, charter, applicant));
        CharterEvents.JOINED.register((server, charter, player) -> {
            refreshAround(server, charter, player);
            announce(server, charter, player);
        });
        CharterEvents.LEFT.register((server, charter, player) -> refreshAround(server, charter, player));
    }

    /**
     * Tells the Director and the new crew member, each if online, that {@code player} has joined, however they did. In
     * chat: a long charter name does not fit the action bar.
     */
    private static void announce(MinecraftServer server, Charter charter, UUID player) {
        ServerPlayer joiner = server.getPlayerList().getPlayer(player);
        if (joiner != null) {
            joiner.sendSystemMessage(Component.translatable("deepcharter.charter.sign_on.success", charter.name()));
        }
        charter.director()
                .map(director -> server.getPlayerList().getPlayer(director))
                .ifPresent(director -> director.sendSystemMessage(Component.translatable(
                        "message.deepcharter.charter.signed_on",
                        Charters.displayName(server, player),
                        charter.name())));
    }

    /** Refreshes the Director of {@code charter} and {@code player}, whose application, roster place or absence just changed. */
    private static void refreshAround(MinecraftServer server, Charter charter, UUID player) {
        ContractTerminal.refresh(server, player);
        charter.director().ifPresent(director -> ContractTerminal.refresh(server, director));
    }
}
