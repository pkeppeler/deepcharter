package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * What fires each transmission of the script ({@code docs/lore/transmissions.md}, which owns the triggers). A breach crossing and
 * standing in a zone are watched here, from the data file's triggers. The event triggers of the data file are the events below, each
 * mapped here to its transmission:
 *
 * <ul>
 *   <li>a charter founded: T01, then the power-on if the world has had it ({@link Transmissions#replayTo});
 *   <li>the town's power switched on: T02, to the charter that put the fuse in with its bonus, and to every other
 *       charter with none;
 *   <li>a charter's first Mole: T06, fired by the hangar as it issues it ({@code MoleIssue});
 *   <li>the Prospector restored: T17, fired by the hangar from its tuning.
 * </ul>
 *
 * A player on no charter fires nothing.
 */
public final class TransmissionTriggers {
    private static final Identifier FOUNDED = id("t01");
    private static final Identifier POWER_ON = id("t02");

    private TransmissionTriggers() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /** A new charter is welcomed first, then sent the power-on if the world had it before the charter existed. */
    public static void onFounded(MinecraftServer server, Charter charter) {
        TransmissionData data = TransmissionData.get(server);
        Transmissions.fire(server, data, charter.id(), FOUNDED);
        Transmissions.replayTo(server, data, charter.id());
    }

    /** The fuse went in: the charter of {@code player} earns the power-on, and every other charter hears it too. */
    public static void onPowered(MinecraftServer server, ServerPlayer player) {
        if (!Charters.isReadable(server)) {
            return;
        }
        Charters.readableCharterOf(server, player.getUUID())
                .ifPresent(charter -> Transmissions.fire(server, charter.id(), POWER_ON));
        TransmissionData data = TransmissionData.get(server);
        Charters.allOrThrow(server).forEach(charter -> Transmissions.replayTo(server, data, charter.id()));
    }

    /** A descent fires the transmissions of the breach into the layer, and the climb out into the surface fires those of the surface. Another ascent fires nothing. */
    public static void onCrossed(Entity entity, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        if (!(entity instanceof ServerPlayer player) || (toLayer < fromLayer && toLayer != LayerChain.SURFACE)) {
            return;
        }
        MinecraftServer server = from.getServer();
        Charters.readableCharterOf(server, player.getUUID())
                .ifPresent(charter -> TransmissionCatalog.forBreach(toLayer)
                        .forEach(transmission -> Transmissions.fire(server, charter.id(), transmission.id())));
    }

    /** Fires the transmissions of the zone each charter member stands in, and of its lower half when they are in that. */
    public static void pollZones(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Charters.readableCharterOf(server, player.getUUID()).ifPresent(charter -> {
                // The poll is also where a bonus that a full account refused is tried again.
                Transmissions.payPending(server, TransmissionData.get(server), charter.id());
                int y = player.getBlockY();
                LayerChain.layerAt(player.level(), y)
                        .ifPresent(band -> Zones.of(band.layer(), band.minY(), band.height(), y)
                                .ifPresent(zone -> {
                                    Zones.Span span = Zones.span(band, zone.index());
                                    boolean lowerHalf = y < span.low() + span.size() / 2;
                                    TransmissionCatalog.forZone(zone.layer(), zone.index(), lowerHalf)
                                            .forEach(transmission ->
                                                    Transmissions.fire(server, charter.id(), transmission.id()));
                                }));
            });
        }
    }
}
