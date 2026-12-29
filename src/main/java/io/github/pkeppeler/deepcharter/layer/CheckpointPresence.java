package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Who stands in Checkpoint's hall (#930). Nothing of Fell's comes in there, and its altimeters ask a crew to go on. A
 * client does not know where the hall lies, so each player is told whether they are in it. Not saved.
 */
public final class CheckpointPresence {
    public static final int VERSION = 1;
    /** Ticks between two looks at who is in it. */
    private static final int LOOK_TICKS = 10;

    private static final AttachmentType<Versioned<Boolean>> INSIDE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "in_checkpoint"),
            builder -> builder.initializer(() -> Versioned.of(false))
                    .syncWith(
                            Versioned.streamCodec(VERSION, ByteBufCodecs.BOOL), AttachmentSyncPredicate.targetOnly()));

    private CheckpointPresence() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getGameTime() % LOOK_TICKS == 0) {
                level.players().forEach(player -> tell(level, player));
            }
        });
    }

    private static void tell(ServerLevel level, ServerPlayer player) {
        boolean inside = isIn(level, player.blockPosition());
        if (inside != isInside(player)) {
            player.setAttached(INSIDE, Versioned.of(inside));
        }
    }

    /** Whether {@code cell} is in the hall of {@code level}. */
    public static boolean isIn(ServerLevel level, BlockPos cell) {
        return CheckpointSites.middle(level)
                .filter(middle -> Checkpoint.holds(middle, cell))
                .isPresent();
    }

    /** Whether {@code player} was in it at the last look. Either side; a client knows it of its own player alone. */
    public static boolean isInside(Player player) {
        return Versioned.readable(player, INSIDE).orElse(false);
    }
}
