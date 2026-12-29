package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
 *   <li>a charter founded: T01, then the power-on if the world has had it ({@link Transmissions#replayTo}). In a town
 *       that has power already it is sent T01's lit wording alone, and never the power-on;
 *   <li>the town lit after the fuse went in: T02, to every charter. It pays nothing: no cash comes before the first
 *       dig;
 *   <li>a charter's first Mole: T06, fired by the hangar as it issues it ({@code MoleIssue});
 *   <li>the Prospector restored: T17, fired by the hangar from its tuning;
 *   <li>a warden of Checkpoint refuses a member: T38, by its recording and not by the zone round it.
 * </ul>
 *
 * A player on no charter fires nothing.
 */
public final class TransmissionTriggers {
    private static final Identifier FOUNDED = id("t01");
    /** The welcome of a charter founded in a town that has its fuse already: it asks for none (#2218). */
    private static final Identifier FOUNDED_LIT = id("t01_lit");

    /** The welcome at the Haul Road's head (#2201): the way to town, not the way to the fuse box. */
    private static final Identifier FOUNDED_ROAD = id("t01_road");

    /** The road's welcome for a charter founded once the town is lit: no fuse to bring. */
    private static final Identifier FOUNDED_ROAD_LIT = id("t01_road_lit");

    private static final Identifier POWER_ON = id("t02");

    private static final Identifier CHECKPOINT = id("t38");

    private TransmissionTriggers() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /** A new charter is welcomed first, then sent the power-on if the world had it before the charter existed. */
    public static void onFounded(MinecraftServer server, Charter charter) {
        TransmissionData data = TransmissionData.get(server);
        TownPower power = TownPower.get(server);
        boolean powered = power.isReadable() && power.powered();
        // A founder whose Mole is at the motor pool, or will be, is sent there. One who has had their Mole already,
        // and not from the pool, is not.
        boolean road = HaulRoad.of(server).isPresent()
                && charter.director()
                        .map(director -> server.getPlayerList().getPlayer(director))
                        .map(director -> SpareFuel.headsForThePool(server, director))
                        .orElse(true);
        if (powered) {
            // Its welcome says the lights are on, so the power-on would say it twice: nothing is replayed.
            // A founder who stands by the hangar is issued there, whatever their record still says.
            boolean byTheHangar = charter.director()
                    .map(director -> server.getPlayerList().getPlayer(director))
                    .filter(director -> nearTheHangar(server, director))
                    .isPresent();
            Transmissions.fire(server, data, charter.id(), road && !byTheHangar ? FOUNDED_ROAD_LIT : FOUNDED_LIT);
            return;
        }
        Transmissions.fire(server, data, charter.id(), road ? FOUNDED_ROAD : FOUNDED);
        Transmissions.replayTo(server, data, charter.id());
    }

    /**
     * Records as fired for {@code charter}, unpaid and sent to nobody, every message a crew has had by the time it is
     * about to work {@code zone} of {@code layer}, for a world started late (#2345).
     *
     * @param inLayer  whether it has been in that layer already
     * @param restored what the restores of the pods it has fired
     */
    public static void passTo(
            MinecraftServer server,
            CharterId charter,
            int layer,
            int zone,
            boolean inLayer,
            Collection<Identifier> restored) {
        TransmissionData data = TransmissionData.get(server);
        if (!data.isReadable()) {
            return;
        }
        List<Transmission> passed = new ArrayList<>();
        // A charter that signed on in the dark has its welcome, and would be told next that the lights are on.
        boolean welcomed = !data.progress(charter).fired().isEmpty();
        passed.add(TransmissionCatalog.require(welcomed ? POWER_ON : FOUNDED_LIT));
        passed.add(TransmissionCatalog.require(Hangar.MOLE_TRANSMISSION));
        for (int above = 1; above <= layer; above++) {
            if (above == layer && !inLayer) {
                break;
            }
            passed.addAll(TransmissionCatalog.forBreach(above));
            int zones = above == layer ? zone : Zones.count(above);
            for (int each = 0; each < zones; each++) {
                passed.addAll(TransmissionCatalog.forZone(above, each, true));
            }
        }
        passed.addAll(TransmissionCatalog.forBreach(LayerChain.SURFACE));
        restored.forEach(id -> passed.add(TransmissionCatalog.require(id)));
        passed.forEach(transmission -> data.fire(charter, transmission));
    }

    /** Files everything {@code charter} has fired in the comms log of {@code player}, unplayed (#2345). */
    public static void file(MinecraftServer server, CharterId charter, UUID player) {
        TransmissionData data = TransmissionData.get(server);
        if (data.isReadable()) {
            data.markSent(charter, player, data.progress(charter).fired().size());
        }
    }

    /**
     * Where a transmission's place is: the depth of its highest row, so that a crew has passed it once its deepest
     * point is as deep. Empty for one with no place below the surface.
     */
    private static OptionalInt placeDepth(Transmission transmission) {
        return switch (transmission.trigger()) {
            case Transmission.Trigger.Event event -> OptionalInt.empty();
            case Transmission.Trigger.Breach breach ->
                breach.toLayer() == LayerChain.SURFACE
                        ? OptionalInt.empty()
                        : OptionalInt.of(
                                depthOf(CampaignBands.layer(breach.toLayer()).maxY()));
            case Transmission.Trigger.Zone zone -> {
                CampaignBands.Band band = CampaignBands.layer(zone.layer());
                Zones.Span span = Zones.span(Zones.count(zone.layer()), band.minY(), band.height(), zone.zone());
                yield OptionalInt.of(depthOf(zone.lowerHalf() ? span.low() + span.size() / 2 - 1 : span.high()));
            }
        };
    }

    private static int depthOf(int y) {
        return LayerTuning.DEFAULT.seaLevel() - y;
    }

    /**
     * One rule for a crew past messages that never fired (#2752), whether its world is older than they are or it flew
     * past their zones: where they are of more than one place, all are fired at once, and only the deepest plays. Those
     * of a single place are left to fire as a member stands in it. Every place from the depth {@code held} down waits.
     */
    public static void catchUp(MinecraftServer server, TransmissionData data, CharterId charter, int held) {
        if (!data.isReadable()) {
            return;
        }
        Optional<Charter> found = Charters.readableFind(server, charter);
        if (found.isEmpty()) {
            return;
        }
        int deepest = found.get().deepestPoint();
        List<Identifier> fired = data.progress(charter).fired();
        List<Transmission> passed = TransmissionCatalog.all().stream()
                .filter(transmission -> !fired.contains(transmission.id()))
                .filter(transmission -> {
                    OptionalInt place = placeDepth(transmission);
                    return place.isPresent() && place.getAsInt() <= deepest && place.getAsInt() < held;
                })
                // Shallowest first, and the script's order within one place: the sort keeps it.
                .sorted(Comparator.comparingInt(
                        transmission -> placeDepth(transmission).orElseThrow()))
                .toList();
        if (passed.stream().map(TransmissionTriggers::placeDepth).distinct().count() > 1) {
            Transmissions.fireFiled(server, data, charter, passed);
        }
    }

    private static boolean nearTheHangar(MinecraftServer server, ServerPlayer player) {
        double reach = HangarTuning.DEFAULT.deliveryRadius();
        return player.level() == server.overworld()
                && Colony.anchor(server, ColonyAnchor.HANGAR)
                        .filter(anchor -> {
                            double dx = player.getX() - (anchor.getX() + 0.5);
                            double dz = player.getZ() - (anchor.getZ() + 0.5);
                            return dx * dx + dz * dz <= reach * reach;
                        })
                        .isPresent();
    }

    /** A warden of Checkpoint has raised its palm at {@code person}: their charter hears it say so, once. True that once. */
    public static boolean onHalted(MinecraftServer server, ServerPlayer person) {
        TransmissionData data = TransmissionData.get(server);
        if (!data.isReadable()) {
            return false;
        }
        Optional<CharterId> charter = Charters.readableCharterOf(server, person.getUUID())
                .map(Charter::id)
                .filter(id -> !data.progress(id).fired().contains(CHECKPOINT));
        charter.ifPresent(id -> Transmissions.fire(server, data, id, CHECKPOINT));
        return charter.isPresent();
    }

    /** Whether this server run has sent the power-on. A charter founded later has it from {@link #onFounded}. */
    private static boolean toldPower;

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!toldPower) {
                toldPower = pollPower(server);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> toldPower = false);
    }

    /**
     * Sends every charter the power-on once the light has reached the far side of the town, so that Joy speaks of a
     * town that is lit. It follows from the saved power, so a restart half way through the lighting still sends it, and
     * a charter is sent it only once. False, sending nothing, before the town is lit. With unreadable transmission data
     * nothing is sent and the answer is true: there is nothing left to poll for.
     */
    // test-seam: TransmissionsTest polls with a power of its own
    public static boolean pollPower(MinecraftServer server) {
        if (!Charters.isReadable(server) || !TownLights.lit(server)) {
            return false;
        }
        TransmissionData data = TransmissionData.get(server);
        if (!data.isReadable()) {
            // Logged once there. It cannot become readable while the server runs, so the polling stops.
            return true;
        }
        Charters.allOrThrow(server).stream()
                .filter(charter -> Stream.of(FOUNDED_LIT, FOUNDED_ROAD_LIT)
                        .noneMatch(data.progress(charter.id()).fired()::contains))
                .forEach(charter -> Transmissions.fire(server, data, charter.id(), POWER_ON));
        return true;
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

    /* Rows at the top of a zone in which its transmissions wait, while the zone's building is shut. */
    private static final int FUSE_ROWS = 6;

    /*
     * True while the member at row y may be at a fuse box (#2206): a message over the screen would cover it, or the
     * moment its fuse is taken. A few rows further down, or the building's power, ends the wait.
     */
    private static boolean holdForFuse(MinecraftServer server, Zones.Zone zone, Zones.Span span, int y) {
        Optional<FuseFinds.Where> here = Optional.of(new FuseFinds.Where.Dig(zone.layer(), zone.index()));
        return y > span.high() - FUSE_ROWS
                && Arrays.stream(Building.values())
                        .anyMatch(building -> FuseFinds.where(building).equals(here)
                                && Buildings.stands(server, building)
                                && !Buildings.isAwake(server, building));
    }

    /** The depth from which a charter's messages wait while a member of it may be at a fuse box. */
    private static Map<CharterId, Integer> heldDepths(MinecraftServer server) {
        Map<CharterId, Integer> held = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            int y = player.getBlockY();
            Charters.readableCharterOf(server, player.getUUID())
                    .ifPresent(charter -> LayerChain.layerAt(player.level(), y)
                            .ifPresent(band -> Zones.of(band.layer(), band.minY(), band.height(), y)
                                    .ifPresent(zone -> {
                                        Zones.Span span = Zones.span(band, zone.index());
                                        if (holdForFuse(server, zone, span, y)) {
                                            CampaignBands.Band whole = CampaignBands.layer(zone.layer());
                                            int top = Zones.span(
                                                            Zones.count(zone.layer()),
                                                            whole.minY(),
                                                            whole.height(),
                                                            zone.index())
                                                    .high();
                                            held.merge(charter.id(), depthOf(top), Math::min);
                                        }
                                    })));
        }
        return held;
    }

    /**
     * Catches up each online member's charter ({@link #catchUp}), then fires the transmissions of the zone each member
     * stands in, and of its lower half when they are in that.
     */
    public static void pollZones(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return;
        }
        Map<CharterId, Integer> held = heldDepths(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Charters.readableCharterOf(server, player.getUUID()).ifPresent(charter -> {
                // The poll is also where a bonus that a full account refused is tried again.
                Transmissions.payPending(server, TransmissionData.get(server), charter.id());
                catchUp(
                        server,
                        TransmissionData.get(server),
                        charter.id(),
                        held.getOrDefault(charter.id(), Integer.MAX_VALUE));
                int y = player.getBlockY();
                LayerChain.layerAt(player.level(), y)
                        .ifPresent(band -> Zones.of(band.layer(), band.minY(), band.height(), y)
                                .ifPresent(zone -> {
                                    Zones.Span span = Zones.span(band, zone.index());
                                    if (holdForFuse(server, zone, span, y)) {
                                        return;
                                    }
                                    boolean lowerHalf = y < span.low() + span.size() / 2;
                                    TransmissionCatalog.forZone(zone.layer(), zone.index(), lowerHalf)
                                            .forEach(transmission ->
                                                    Transmissions.fire(server, charter.id(), transmission.id()));
                                }));
            });
        }
    }
}
