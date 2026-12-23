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
import java.util.Objects;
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
import org.jspecify.annotations.Nullable;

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
     * A trip that may go now, or why it may not.
     *
     * @param refusal    the line that says why not, when it may not
     * @param traveller  the pod or the person who goes
     * @param to         the level they arrive in
     * @param spot       where they arrive
     * @param fare       what it costs
     * @param viewer     the charter that pays
     * @param departFrom the plate the traveller stands on while the count runs, for a trip home
     */
    record Plan(
            Optional<Component> refusal,
            @Nullable Entity traveller,
            @Nullable ServerLevel to,
            @Nullable Vec3 spot,
            long fare,
            @Nullable CharterId viewer,
            Optional<PadData.Plate> departFrom) {
        private static Plan refused(Component line) {
            return new Plan(Optional.of(line), null, null, null, 0, null, Optional.empty());
        }

        private static Plan refused(String key) {
            return refused(Component.translatable("message.deepcharter.pad." + key));
        }
    }

    /**
     * Presses a trip for {@code player}, and their pod with everyone aboard if they are its pilot, from the terminal at
     * {@code pos}: to Prosperity from an outpost, or from the town to the plate of {@code owner} in {@code layer}.
     * Empty when the count has begun ({@link PadCountdown}), or why not.
     */
    // test-seam: PadTest reads the refusal's own line, which the terminal only shows the player a tick later
    public static Optional<Component> send(
            ServerPlayer player, Optional<Charter> charter, BlockPos pos, int layer, UUID owner) {
        Plan plan = plan(player, charter, pos, layer, owner);
        if (plan.refusal().isEmpty()) {
            PadCountdown.start(player, plan, () -> plan(player, charter, pos, layer, owner));
        }
        return plan.refusal();
    }

    /** Everything that can refuse a trip, read and changed nothing but a plate that is gone, which is forgotten. */
    private static Plan plan(ServerPlayer player, Optional<Charter> charter, BlockPos pos, int layer, UUID owner) {
        ServerLevel from = player.level();
        MinecraftServer server = from.getServer();
        if (!Buildings.isAwake(server, Building.HOIST_HOUSE)) {
            return Plan.refused("dark");
        }
        PadData data = PadData.get(server);
        OutpostData outposts = OutpostData.get(server);
        if (!data.isReadable() || !outposts.isReadable()) {
            return Plan.refused("unreadable");
        }
        if (charter.isEmpty()) {
            return Plan.refused(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        CharterId viewer = charter.get().id();
        Optional<PodEntity> pod = Optional.empty();
        if (player.getVehicle() != null) {
            if (!(player.getVehicle() instanceof PodEntity seated)) {
                return Plan.refused("dismount");
            }
            if (seated.getControllingPassenger() != player) {
                return Plan.refused("not_pilot");
            }
            if (!Terminals.isParkedAt(seated, pos)) {
                return Plan.refused("not_parked");
            }
            pod = Optional.of(seated);
        }
        Optional<Component> loaded = pod.flatMap(PadCargo::refusal);
        if (loaded.isPresent()) {
            return Plan.refused(loaded.get());
        }
        Entity traveller = pod.<Entity>map(found -> found).orElse(player);
        for (Entity rider : traveller.getSelfAndPassengers().toList()) {
            if (rider instanceof ServerPlayer person) {
                Optional<ItemStack> dug = PadCargo.mined(person);
                if (dug.isPresent()) {
                    // The whole line is too long for the bar, so it goes to chat, to the one who pressed.
                    player.sendSystemMessage(Component.translatable(
                            "message.deepcharter.pad_carries_detail",
                            person.getDisplayName(),
                            dug.get().getHoverName()));
                    return Plan.refused("carries");
                }
            }
        }

        OptionalInt here = outpostSide(from, pos);
        boolean home = here.isPresent();
        Optional<PadData.Plate> plate = home
                ? outposts.containing(here.getAsInt(), pos).flatMap(hall -> data.of(hall.charter(), hall.layer()))
                : data.of(new CharterId(owner), layer);
        if (plate.isEmpty()) {
            return Plan.refused("no_plate");
        }
        if (!mayUse(server, viewer, plate.get().charter())) {
            return Plan.refused("closed");
        }
        ServerLevel outpost = server.getLevel(plate.get().dimension());
        if (outpost == null || !PadPlates.isThere(outpost, plate.get().pos())) {
            data.forget(plate.get().charter(), plate.get().layer());
            return Plan.refused("no_plate");
        }

        if (home && !onPlate(traveller, plate.get().pos())) {
            return Plan.refused(pod.isPresent() ? "park_on_plate" : "stand_on_plate");
        }

        ServerLevel to = home ? server.overworld() : outpost;
        Optional<BlockPos> feet = home ? apron(server) : Optional.of(plate.get().pos());
        if (feet.isEmpty()) {
            return Plan.refused("no_town");
        }
        if (!traveller.canUsePortal(true) || !traveller.canTeleport(from, to)) {
            return Plan.refused("blocked");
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
            return Plan.refused(home ? "apron_full" : "no_room");
        }

        int mass = pod.map(found -> PadFare.pod(
                        found.chassis().seats(), found.getPassengers().size()))
                .orElseGet(PadFare::onFoot);
        long fare = fare(server, plate.get(), mass);
        long account =
                Charters.readableFind(server, viewer).map(Charter::account).orElse(0L);
        if (account < fare) {
            return Plan.refused(Component.translatable("message.deepcharter.pad.cannot_pay_fare", Money.format(fare)));
        }
        return new Plan(Optional.empty(), traveller, to, spot.get(), fare, viewer, home ? plate : Optional.empty());
    }

    /** True when {@code traveller} stands on the plate at {@code plate}. */
    private static boolean onPlate(Entity traveller, BlockPos plate) {
        double reach =
                traveller instanceof PodEntity ? PadTuning.DEFAULT.podOnPlate() : PadTuning.DEFAULT.personOnPlate();
        Vec3 centre = Vec3.atBottomCenterOf(plate);
        double dx = traveller.getX() - centre.x;
        double dz = traveller.getZ() - centre.z;
        return dx * dx + dz * dz <= reach * reach && Math.abs(traveller.getY() - centre.y) < 1.5;
    }

    /** Takes the fare and moves the traveller of a {@code plan} that did not refuse. Empty when they went. */
    static Optional<Component> go(Plan plan) {
        Entity traveller = Objects.requireNonNull(plan.traveller(), "a plan that goes has a traveller");
        ServerLevel to = Objects.requireNonNull(plan.to(), "a plan that goes has a level");
        Vec3 spot = Objects.requireNonNull(plan.spot(), "a plan that goes has a spot");
        CharterId viewer = Objects.requireNonNull(plan.viewer(), "a plan that goes has a payer");
        ServerLevel from = (ServerLevel) traveller.level();
        MinecraftServer server = from.getServer();
        long fare = plan.fare();
        Optional<CharterRefusal> refused = Charters.spend(server, viewer, fare);
        if (refused.isPresent()) {
            return Optional.of(refused.get().message());
        }
        Vec3 departure = traveller.position();
        Entity arrived = Teleports.arrive(traveller, to, spot).orElse(null);
        if (arrived == null) {
            Charters.deposit(server, viewer, fare);
            return line("blocked");
        }
        Teleports.sound(from, departure);
        Teleports.sound(to, spot);
        for (Entity rider : arrived.getSelfAndPassengers().toList()) {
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
