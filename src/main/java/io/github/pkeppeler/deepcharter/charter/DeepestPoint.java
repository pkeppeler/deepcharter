package io.github.pkeppeler.deepcharter.charter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * Raises each charter's deepest point from play: a member standing deeper than the charter has ever been, on foot or in a pod,
 * sets a new record. The depth is the one the HUD altimeter shows ({@link Depth#of}), so a teleport or a fall counts as well as a bore.
 * Only the surface and the layers count, and only a player in survival or adventure: a spectator or a creative player moves through rock
 * for free, and the Nether has a depth of its own that means nothing here.
 */
public final class DeepestPoint {
    private static final int VERSION = 1;

    /** The depth a pad brought a player to that their charter had not reached, kept until it stops mattering. */
    private record Borne(int depth) {
        private static final MapCodec<Borne> BODY = Codec.INT.fieldOf("depth").xmap(Borne::new, Borne::depth);
    }

    private static final AttachmentType<Versioned<Borne>> BY_PAD = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "deepest_by_pad"),
            builder -> builder.persistent(Versioned.codec(VERSION, Borne.BODY))
                    .initializer(() -> Versioned.of(new Borne(0)))
                    .copyOnDeath());

    private DeepestPoint() {}

    /**
     * Loads this class at init, so the attachment is registered before any player's data is read. Fabric drops an entry
     * whose type it does not know, and the next save loses it.
     */
    static void init() {}

    /**
     * A pad has brought {@code player} to {@code depth}. While that is below their charter's record, nothing they stand
     * at counts, until the charter gets there by its own way or they are back above its record.
     */
    public static void arrivedByPad(ServerPlayer player, int depth) {
        player.setAttached(BY_PAD, Versioned.of(new Borne(depth)));
    }

    /** Whether a pad still holds {@code player}'s depth back, forgetting it once it cannot. */
    private static boolean stillBorne(ServerPlayer player, int record, int depth) {
        Optional<Borne> borne = Versioned.readable(player, BY_PAD);
        if (borne.isEmpty() || borne.get().depth() == 0) {
            return false;
        }
        if (record >= borne.get().depth() || depth <= record) {
            player.removeAttached(BY_PAD);
            return false;
        }
        return true;
    }

    private static boolean counts(ServerPlayer player) {
        GameType mode = player.gameMode.getGameModeForPlayer();
        if (mode != GameType.SURVIVAL && mode != GameType.ADVENTURE) {
            return false;
        }
        return LayerChain.bandAt(player.level(), player.getBlockY()).isPresent();
    }

    /** Checks every online member against their charter's record. A player on no charter, or unreadable saved charters, change nothing. */
    public static void poll(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!counts(player)) {
                continue;
            }
            Charters.readableCharterOf(server, player.getUUID()).ifPresent(charter -> {
                int depth = Depth.of(player.level(), player.getBlockY());
                if (stillBorne(player, charter.deepestPoint(), depth)) {
                    return;
                }
                if (depth > charter.deepestPoint()) {
                    Charters.recordDeepestPoint(server, charter.id(), depth);
                }
            });
        }
    }
}
