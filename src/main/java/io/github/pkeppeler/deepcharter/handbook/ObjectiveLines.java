package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.command.FeatureCommands;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Sends each player their {@link ObjectiveLine} when it changes (ADR 0208). */
public final class ObjectiveLines {
    /** What each player was last sent. */
    private static final Map<UUID, Optional<ObjectiveLine>> SENT = new HashMap<>();

    /** The layout's dig yard, read once a server run. */
    private static Optional<ColonyLayout.DigYard> digYard = Optional.empty();

    private static boolean digYardRead;

    private ObjectiveLines() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(ObjectivePayload.TYPE, ObjectivePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ObjectiveTogglePayload.TYPE, ObjectiveTogglePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ObjectiveTogglePayload.TYPE, (payload, context) -> {
            toggle(context.server(), context.player());
            send(context.server(), context.player());
        });
        FeatureCommands.register(
                "objective",
                root -> root.then(Commands.literal("off").executes(context -> set(context.getSource(), true)))
                        .then(Commands.literal("on").executes(context -> set(context.getSource(), false))));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % HandbookTuning.DEFAULT.triggerPollTicks() == 0) {
                server.getPlayerList().getPlayers().forEach(player -> send(server, player));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> SENT.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SENT.clear();
            digYardRead = false;
        });
    }

    /**
     * Hides the line {@code player} has now until it says something else, or shows the hidden one again. Nothing while
     * the line is off for good.
     */
    // test-seam: the server test presses the key's path for a mock player
    public static void toggle(MinecraftServer server, ServerPlayer player) {
        ObjectiveSettings settings = ObjectiveSettings.of(player);
        if (settings.off()) {
            return;
        }
        Optional<String> hidden = settings.hidden().isPresent()
                ? Optional.empty()
                : ObjectiveLine.of(server, player).map(ObjectiveLines::keyOf);
        ObjectiveSettings.store(player, new ObjectiveSettings(false, hidden));
    }

    /** The line to show {@code player}: none while they have hidden it. A different line ends the hiding. */
    // test-seam: the server test reads what a mock player would be sent
    public static Optional<ObjectiveLine> shownTo(MinecraftServer server, ServerPlayer player) {
        ObjectiveSettings settings = ObjectiveSettings.of(player);
        if (settings.off()) {
            return Optional.empty();
        }
        Optional<ObjectiveLine> line = ObjectiveLine.of(server, player);
        if (settings.hidden().isEmpty() || line.isEmpty()) {
            return line;
        }
        if (settings.hidden().equals(line.map(ObjectiveLines::keyOf))) {
            return Optional.empty();
        }
        ObjectiveSettings.store(player, ObjectiveSettings.DEFAULT);
        return line;
    }

    private static String keyOf(ObjectiveLine line) {
        return line.text().getContents() instanceof TranslatableContents words
                ? words.getKey()
                : line.text().getString();
    }

    private static int set(CommandSourceStack source, boolean off) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ObjectiveSettings.setOff(player, off);
        source.sendSuccess(
                () -> Component.translatable(
                        off ? "deepcharter.objective_setting.off" : "deepcharter.objective_setting.on"),
                false);
        send(source.getServer(), player);
        return 1;
    }

    static Optional<ColonyLayout.DigYard> digYard(MinecraftServer server) {
        if (!digYardRead) {
            digYard = ColonyLayout.read(server).digYard();
            digYardRead = true;
        }
        return digYard;
    }

    private static void send(MinecraftServer server, ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, ObjectivePayload.TYPE)) {
            return;
        }
        Optional<ObjectiveLine> line = shownTo(server, player);
        if (!line.equals(SENT.put(player.getUUID(), line))) {
            ServerPlayNetworking.send(player, new ObjectivePayload(line));
        }
    }
}
