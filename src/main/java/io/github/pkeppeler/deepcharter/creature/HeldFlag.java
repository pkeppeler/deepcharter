package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Tells a player's own client that something has hold of them ({@link PlayerHolds#any}), for what waits on the client
 * meanwhile (#2752), so a new creature needs no code there. The flag is an attachment synced to that player alone. It
 * is not saved and not kept at death, so it is off for one who has just joined or come back to life, and it is taken
 * off at a change of level until the next look says otherwise.
 */
public final class HeldFlag {
    private static final AttachmentType<Boolean> HELD = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "held"),
            builder -> builder.syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.targetOnly()));

    private HeldFlag() {}

    /** Whether the server has said that something holds {@code player}. Both sides. */
    public static boolean on(Player player) {
        return Boolean.TRUE.equals(player.getAttached(HELD));
    }

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(
                server -> server.getPlayerList().getPlayers().forEach(HeldFlag::look));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
                (player, from, to) -> player.removeAttached(HELD));
    }

    private static void look(ServerPlayer player) {
        boolean held = PlayerHolds.any(player);
        if (held == on(player)) {
            return;
        }
        if (held) {
            player.setAttached(HELD, true);
        } else {
            player.removeAttached(HELD);
        }
    }
}
