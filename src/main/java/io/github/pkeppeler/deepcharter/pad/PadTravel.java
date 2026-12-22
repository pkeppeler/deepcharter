package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.Teleports;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The trips by pad (ADR 0217). Each outpost's plate is paired with Prosperity: from the town to a plate, or from a
 * plate's hall home. A pilot goes with their pod and everyone aboard; a person on foot goes alone. Everything that can
 * refuse comes before the first change, so a refused trip moves nothing and costs nothing, and the move is done in one
 * tick, so there is no half-made trip to log out of.
 */
public final class PadTravel {
    /** Blocks in front of the colony's fuel pump where the apron's parking spot is (tools/colony/town.py). */
    private static final int APRON_AHEAD = 3;

    private PadTravel() {}

    /** The outpost layer the terminal at {@code pos} stands in, or empty for one in the town. */
    private static OptionalInt outpostSide(ServerLevel level, BlockPos pos) {
        return OutpostRates.layerOf(level, pos.getY());
    }

    /** What the screen of the terminal at {@code pos} shows {@code player}. Never throws. */
    static PadView view(MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        boolean awake = Buildings.isAwake(server, Building.HOIST_HOUSE);
        PadData data = PadData.get(server);
        OutpostData outposts = OutpostData.get(server);
        if (!awake || charter.isEmpty() || !data.isReadable() || !outposts.isReadable()) {
            return new PadView(awake, List.of());
        }
        int mass = player.getVehicle() instanceof PodEntity pod
                ? PadFare.pod(pod.chassis().seats(), pod.getPassengers().size())
                : PadFare.onFoot();
        CharterId viewer = charter.get().id();
        ServerLevel level = player.level();
        OptionalInt layer = outpostSide(level, pos);
        List<PadView.Destination> destinations = new ArrayList<>();
        if (layer.isPresent()) {
            outposts.containing(layer.getAsInt(), pos)
                    .flatMap(hall -> data.of(hall.charter(), hall.layer()))
                    .filter(plate -> mayUse(server, viewer, plate.charter()))
                    .ifPresent(plate -> destinations.add(
                            new PadView.Destination(true, 0, plate.charter().value(), "", fare(server, plate, mass))));
        } else {
            data.all().stream()
                    .filter(plate -> mayUse(server, viewer, plate.charter()))
                    .sorted(Comparator.comparing(
                                    (PadData.Plate plate) -> !plate.charter().equals(viewer))
                            .thenComparingInt(PadData.Plate::layer))
                    .forEach(plate -> destinations.add(new PadView.Destination(
                            false,
                            plate.layer(),
                            plate.charter().value(),
                            plate.charter().equals(viewer)
                                    ? ""
                                    : Charters.readableFind(server, plate.charter())
                                            .map(Charter::name)
                                            .orElse(""),
                            fare(server, plate, mass))));
        }
        return new PadView(true, destinations);
    }

    private static long fare(MinecraftServer server, PadData.Plate plate, int mass) {
        ServerLevel level = server.getLevel(plate.dimension());
        return level == null ? 0 : PadFare.of(Depth.of(level, plate.pos().getY()), mass);
    }

    /** True when {@code viewer} may use {@code owner}'s plates: their own, or a charter's that shares its outposts. */
    private static boolean mayUse(MinecraftServer server, CharterId viewer, CharterId owner) {
        return viewer.equals(owner)
                || Charters.readableFind(server, owner)
                        .filter(Charter::outpostsShared)
                        .filter(charter -> !charter.dormant())
                        .isPresent();
    }

    /**
     * Sends {@code player}, and their pod with everyone aboard if they are its pilot, from the terminal at {@code pos}:
     * to Prosperity from an outpost, or from the town to the plate of {@code owner} in {@code layer}. Empty when they
     * went, or why not.
     */
    // test-seam: PadTest reads the refusal's own line, which the terminal only shows the player a tick later
    public static Optional<Component> send(
            ServerPlayer player, Optional<Charter> charter, BlockPos pos, int layer, UUID owner) {
        ServerLevel from = player.level();
        MinecraftServer server = from.getServer();
        if (!Buildings.isAwake(server, Building.HOIST_HOUSE)) {
            return line("dark");
        }
        PadData data = PadData.get(server);
        OutpostData outposts = OutpostData.get(server);
        if (!data.isReadable() || !outposts.isReadable()) {
            return line("unreadable");
        }
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        CharterId viewer = charter.get().id();
        Optional<PodEntity> pod = Optional.empty();
        if (player.getVehicle() != null) {
            if (!(player.getVehicle() instanceof PodEntity seated)) {
                return line("dismount");
            }
            if (seated.getControllingPassenger() != player) {
                return line("not_pilot");
            }
            if (!Terminals.isParkedAt(seated, pos)) {
                return line("not_parked");
            }
            pod = Optional.of(seated);
        }
        Optional<Component> loaded = pod.flatMap(PadCargo::refusal);
        if (loaded.isPresent()) {
            return loaded;
        }
        Entity traveller = pod.<Entity>map(found -> found).orElse(player);
        for (Entity rider : traveller.getSelfAndPassengers().toList()) {
            if (rider instanceof ServerPlayer person) {
                Optional<ItemStack> dug = PadCargo.mined(person);
                if (dug.isPresent()) {
                    // The whole line is too long for the bar, so it goes to chat, to the one who pressed.
                    player.sendSystemMessage(Component.translatable(
                            "message.deepcharter.pad.carries_detail",
                            person.getDisplayName(),
                            dug.get().getHoverName()));
                    return line("carries");
                }
            }
        }

        OptionalInt here = outpostSide(from, pos);
        boolean home = here.isPresent();
        Optional<PadData.Plate> plate = home
                ? outposts.containing(here.getAsInt(), pos).flatMap(hall -> data.of(hall.charter(), hall.layer()))
                : data.of(new CharterId(owner), layer);
        if (plate.isEmpty()) {
            return line("no_plate");
        }
        if (!mayUse(server, viewer, plate.get().charter())) {
            return line("closed");
        }
        ServerLevel outpost = server.getLevel(plate.get().dimension());
        if (outpost == null || !PadPlates.isThere(outpost, plate.get().pos())) {
            data.forget(plate.get().charter(), plate.get().layer());
            return line("no_plate");
        }

        ServerLevel to = home ? server.overworld() : outpost;
        Optional<BlockPos> feet = home ? apron(server) : Optional.of(plate.get().pos());
        if (feet.isEmpty()) {
            return line("no_town");
        }
        if (!traveller.canUsePortal(true) || !traveller.canTeleport(from, to)) {
            return line("blocked");
        }
        Optional<Vec3> spot = PadLanding.near(
                to,
                traveller,
                feet.get(),
                cell -> home
                        || outposts.containing(plate.get().layer(), feet.get())
                                .map(hall -> hall.encloses(cell))
                                .orElse(false));
        if (spot.isEmpty()) {
            return line(home ? "apron_full" : "no_room");
        }

        int mass = pod.map(found -> PadFare.pod(
                        found.chassis().seats(), found.getPassengers().size()))
                .orElseGet(PadFare::onFoot);
        long fare = fare(server, plate.get(), mass);
        long account =
                Charters.readableFind(server, viewer).map(Charter::account).orElse(0L);
        if (account < fare) {
            return Optional.of(Component.translatable("message.deepcharter.pad.cannot_pay", Money.format(fare)));
        }
        Optional<CharterRefusal> refused = Charters.spend(server, viewer, fare);
        if (refused.isPresent()) {
            return Optional.of(refused.get().message());
        }
        Vec3 departure = traveller.position();
        if (Teleports.arrive(traveller, to, spot.get()).isEmpty()) {
            Charters.deposit(server, viewer, fare);
            return line("blocked");
        }
        Teleports.sound(from, departure);
        Teleports.sound(to, spot.get());
        for (Entity rider : traveller.getSelfAndPassengers().toList()) {
            if (rider instanceof ServerPlayer person) {
                person.sendOverlayMessage(
                        Component.translatable("message.deepcharter.pad.arrived", Money.format(fare)));
            }
        }
        return Optional.empty();
    }

    /** Where pods and people land in the town: the parking spot of the apron, in front of the fuel pump. */
    private static Optional<BlockPos> apron(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.FUEL_PUMP)
                .map(pump -> pump.relative(ColonyLayout.read(server).facing(ColonyAnchor.FUEL_PUMP), APRON_AHEAD));
    }

    private static Optional<Component> line(String key) {
        return Optional.of(Component.translatable("message.deepcharter.pad." + key));
    }
}
