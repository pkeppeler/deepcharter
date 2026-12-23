package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Whether a player has had their share from the hauler's toolbox (#2200), for that player's own client, whose block
 * readout says so. The truth is {@link HaulRoadData}; this is sent from it and never saved.
 */
public final class HaulShare {
    private static final int VERSION = 1;

    private static final AttachmentType<Versioned<Boolean>> TAKEN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "haul_share"),
            builder -> builder.initializer(() -> Versioned.of(false))
                    .syncWith(
                            Versioned.streamCodec(VERSION, ByteBufCodecs.BOOL), AttachmentSyncPredicate.targetOnly()));

    private HaulShare() {}

    static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> send(handler.getPlayer()));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> send(newPlayer));
    }

    /** Server only: tells the player's client what the saved data holds. */
    static void send(ServerPlayer player) {
        boolean taken = HaulRoadData.readable(player.level().getServer())
                .map(data -> data.supplied(player.getUUID()))
                .orElse(false);
        player.setAttached(TAKEN, Versioned.of(taken));
    }

    /** As last sent, on either side. */
    static boolean taken(Player player) {
        return Versioned.readable(player, TAKEN).orElse(false);
    }
}
