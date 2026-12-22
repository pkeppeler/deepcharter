package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * The one line that says where to go first (ADR 0206): a player who joins the world on no charter, inside the
 * Continuity Office or at the Haul Road's head, is told in chat how to reach the contract terminal there. Anywhere
 * else the words would not be true, so nothing is said.
 */
public final class ShiftStartLine {
    /** The office cabin reaches this far round its anchor, in blocks, and this high over it. */
    private static final int HALF_WIDTH = 4;

    private static final int HEADROOM = 3;

    /** The road head's spawn spots and terminal are this near the middle of the road there. */
    private static final double ROAD_HEAD_REACH = 16;

    private ShiftStartLine() {}

    static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> greet(server, handler.getPlayer()));
    }

    /**
     * Public so that a test can greet a player it has put in place. Does nothing while the saved charters are
     * unreadable.
     */
    public static void greet(MinecraftServer server, ServerPlayer player) {
        if (!Charters.isReadable(server)
                || Charters.readableCharterOf(server, player.getUUID()).isPresent()) {
            return;
        }
        if (inOffice(server, player)) {
            player.sendSystemMessage(Component.translatable("deepcharter.handbook.shift_start"));
        } else if (atRoadHead(server, player)) {
            player.sendSystemMessage(Component.translatable("deepcharter.handbook.shift_start_road"));
        }
    }

    private static boolean atRoadHead(MinecraftServer server, ServerPlayer player) {
        return player.level().dimension() == Level.OVERWORLD
                && HaulRoad.of(server)
                        .filter(road -> player.blockPosition()
                                .closerThan(road.roadHead().pos(), ROAD_HEAD_REACH))
                        .isPresent();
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
