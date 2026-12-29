package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.creature.listener.Rings;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What the Great Listener (#929) is to one player's charter, for their own client: where its lair lies once one of them
 * has stood in it, and whether they have driven it off. The Halls are silent for a charter that has: their chime stops,
 * and no small Listener in them wakes to what the charter's people, pods and outposts do. The truth is {@link LairData}
 * and {@link GreatListenerData}; this is worked out from them and never saved.
 */
public final class GreatListenerSigns {
    private static final int VERSION = 1;
    private static final int CHECK_TICKS = 20;
    /** How near somebody is who may have made a ring that names nobody. */
    private static final double NEAR = 48;

    /**
     * What a client is told.
     *
     * @param lair   the middle of its lair, once found
     * @param silent whether it is driven off
     */
    public record Signs(Optional<GlobalPos> lair, boolean silent) {
        public static final Signs NONE = new Signs(Optional.empty(), false);
        private static final StreamCodec<ByteBuf, Signs> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(GlobalPos.STREAM_CODEC),
                Signs::lair,
                ByteBufCodecs.BOOL,
                Signs::silent,
                Signs::new);
    }

    private static final AttachmentType<Versioned<Signs>> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener_signs"),
            builder -> builder.initializer(() -> Versioned.of(Signs.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, Signs.STREAM), AttachmentSyncPredicate.targetOnly()));

    private GreatListenerSigns() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                server.getPlayerList().getPlayers().forEach(GreatListenerSigns::refresh);
            }
        });
        Listeners.deafTo((level, at, ring) -> isInTheHalls(level, at) && isOfTheSilent(level, ring));
    }

    /** As last sent, on either side. */
    public static Signs of(Player player) {
        return Versioned.readable(player, TYPE).orElse(Signs.NONE);
    }

    /** Whether {@code at} is in the Singing Halls, on either side. */
    public static boolean isInTheHalls(Level level, Vec3 at) {
        int y = (int) Math.floor(at.y);
        return LayerChain.layerAt(level, y)
                .filter(band -> band.layer() == Lairs.LAYER && Zones.index(band, y) == Lairs.HALLS)
                .isPresent();
    }

    /** Tells {@code player}'s client what differs from what it holds. */
    // test-seam: a test has a world with a lair only for a moment
    public static void refresh(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Signs now = Charters.readableCharterOf(server, player.getUUID())
                .map(Charter::id)
                .map(charter -> new Signs(
                        LairData.lair(server)
                                .filter(lair -> LairData.isFound(server, charter))
                                .map(LairData.Lair::middle),
                        GreatListenerData.of(server, charter).isBeaten()))
                .orElse(Signs.NONE);
        if (!now.equals(of(player))) {
            player.setAttached(TYPE, Versioned.of(now));
        }
    }

    /** Whether {@code ring} is the doing of charters that have all driven it off. */
    // test-seam: a test asks of a machine's ring, which only an outpost that stands makes
    public static boolean isOfTheSilent(ServerLevel level, Rings.Ring ring) {
        MinecraftServer server = level.getServer();
        List<Optional<CharterId>> charters = makers(level, ring).toList();
        return !charters.isEmpty()
                && charters.stream()
                        .allMatch(charter -> charter.filter(
                                        id -> GreatListenerData.of(server, id).isBeaten())
                                .isPresent());
    }

    /**
     * The charters behind {@code ring}, empty for a person of none: whoever made it, or, where it names nobody, all who
     * are near it. A machine's is its outpost's.
     */
    private static Stream<Optional<CharterId>> makers(ServerLevel level, Rings.Ring ring) {
        MinecraftServer server = level.getServer();
        if (ring.cause() == Rings.Cause.MACHINE) {
            OutpostData outposts = OutpostData.get(server);
            return outposts.isReadable()
                    ? outposts.all().stream()
                            .filter(outpost -> outpost.dimension().equals(level.dimension())
                                    && Vec3.atCenterOf(outpost.centre()).closerThan(ring.at(), NEAR))
                            .map(outpost -> Optional.of(outpost.charter()))
                    : Stream.empty();
        }
        // entity-query: what rang a moment ago is loaded, and where it is gone those near the ring stand in for it
        Entity maker = ring.maker() == null ? null : level.getEntity(ring.maker());
        List<ServerPlayer> made = maker == null
                ? List.of()
                : Stream.concat(Stream.of(maker), maker.getPassengers().stream())
                        .filter(ServerPlayer.class::isInstance)
                        .map(ServerPlayer.class::cast)
                        .toList();
        // A pod that rings with nobody aboard is the doing of whoever stands by it.
        Stream<ServerPlayer> people = made.isEmpty()
                ? level.players().stream()
                        .filter(player ->
                                !player.isSpectator() && player.position().closerThan(ring.at(), NEAR))
                : made.stream();
        return people.map(
                player -> Charters.readableCharterOf(server, player.getUUID()).map(Charter::id));
    }
}
