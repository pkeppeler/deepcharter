package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.function.Predicate;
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
 * One yes or no that the server says of a player and tells that player's client alone. The server looks once a tick. It
 * is an attachment that is not saved and not kept at death, so it is off for one who has just joined or come back to
 * life, and it is taken off at a change of level until the next look says otherwise.
 */
final class SyncedFlag {
    private final AttachmentType<Boolean> type;
    private final Predicate<ServerPlayer> answer;

    SyncedFlag(String path, Predicate<ServerPlayer> answer) {
        this.type = AttachmentRegistry.create(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path),
                builder -> builder.syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.targetOnly()));
        this.answer = answer;
    }

    boolean on(Player player) {
        return Boolean.TRUE.equals(player.getAttached(type));
    }

    void init() {
        ServerTickEvents.END_SERVER_TICK.register(
                server -> server.getPlayerList().getPlayers().forEach(this::look));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(
                (player, from, to) -> player.removeAttached(type));
    }

    private void look(ServerPlayer player) {
        boolean says = answer.test(player);
        if (says == on(player)) {
            return;
        }
        if (says) {
            player.setAttached(type, true);
        } else {
            player.removeAttached(type);
        }
    }
}
