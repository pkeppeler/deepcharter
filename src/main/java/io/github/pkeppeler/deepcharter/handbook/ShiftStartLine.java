package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * The one line that says where to go first (ADR 0206): a player who joins the world on no charter, inside the
 * Continuity Office, is told in chat how to reach the contract terminal. Anywhere else the words would not be true,
 * so nothing is said.
 */
public final class ShiftStartLine {
    /** The office cabin reaches this far round its anchor, in blocks, and this high over it. */
    private static final int HALF_WIDTH = 4;

    private static final int HEADROOM = 3;

    private ShiftStartLine() {}

    static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> greet(server, handler.getPlayer()));
    }

    /**
     * Public so that a test can greet a player it has put in place. Does nothing while the saved charters are
     * unreadable.
     */
    public static void greet(MinecraftServer server, ServerPlayer player) {
        if (Charters.isReadable(server)
                && Charters.readableCharterOf(server, player.getUUID()).isEmpty()
                && inOffice(server, player)) {
            player.sendSystemMessage(Component.translatable("deepcharter.handbook.shift_start"));
        }
    }

    private static boolean inOffice(MinecraftServer server, ServerPlayer player) {
        return Colony.anchor(server, ColonyAnchor.CONTINUITY_OFFICE)
                .filter(office ->
                        player.level().dimension() == Level.OVERWORLD && within(player.blockPosition(), office))
                .isPresent();
    }

    private static boolean within(BlockPos at, BlockPos office) {
        return Math.abs(at.getX() - office.getX()) <= HALF_WIDTH
                && Math.abs(at.getZ() - office.getZ()) <= HALF_WIDTH
                && at.getY() >= office.getY()
                && at.getY() <= office.getY() + HEADROOM;
    }
}
