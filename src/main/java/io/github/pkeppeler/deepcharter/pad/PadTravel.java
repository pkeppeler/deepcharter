package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.DeepestPoint;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.DebtNotices;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostAccess;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.Teleports;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The trips by pad (ADR 0217). Each outpost's plate is paired with Prosperity: from the town to a plate, or from a
 * plate's hall home. A pilot goes with their pod and everyone aboard; a person on foot goes alone. Everything that can
 * refuse comes before the first change, so a refused trip moves nothing and costs nothing, and the move is done in one
 * tick, so there is no half-made trip to log out of.
 */
public final class PadTravel {
    /** Blocks in front of the colony's fuel pump where the apron's parking spot is (tools/colony/town.py). */
    private static final int APRON_AHEAD = 3;

    private static final Logger LOGGER = LoggerFactory.getLogger(DeepCharter.MOD_ID);

    private PadTravel() {}

    /** The outpost layer the terminal at {@code pos} stands in, or empty for one in the town. */
    private static OptionalInt outpostSide(ServerLevel level, BlockPos pos) {
        return OutpostRates.layerOf(level, pos.getY());
    }

    /** What the screen of the terminal at {@code pos} shows {@code player}. Changes nothing and never throws. */
    static PadView view(MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        boolean awake = Buildings.isAwake(server, Building.HOIST_HOUSE);
        PadData data = PadData.get(server);
        OutpostData outposts = OutpostData.get(server);
        Optional<PodEntity> pod =
                player.getVehicle() instanceof PodEntity seated ? Optional.of(seated) : Optional.empty();
        int aboard = pod.map(found -> found.getPassengers().size() - 1).orElse(0);
        String serial = pod.flatMap(PodComponents::registration)
                .map(PodComponents.Registration::serial)
                .orElse("");
        Optional<String> desk = charter.flatMap(found -> PadDesk.refusal(server, player, found));
        boolean departing = PadCountdown.isCounting(player);
        if (!awake || charter.isEmpty() || !data.isReadable() || !outposts.isReadable()) {
            return new PadView(awake, departing, List.of(), Optional.empty(), serial, aboard, desk);
        }
        int mass = mass(pod.<Entity>map(found -> found).orElse(player));
        CharterId viewer = charter.get().id();
        long account = charter.get().account();
        ServerLevel level = player.level();
        OptionalInt layer = outpostSide(level, pos);
        // A person on foot may go home on the charter's debt, so their fare is never too dear.
        boolean onDebt = layer.isPresent() && pod.isEmpty();
        List<PadView.Destination> destinations = new ArrayList<>();
        if (layer.isPresent()) {
            homePlate(outposts, data, layer.getAsInt(), pos)
                    .filter(plate -> OutpostAccess.mayUse(server, viewer, plate.charter()))
                    .ifPresent(plate -> {
                        long fare = fare(server, plate, mass).dollars();
                        destinations.add(new PadView.Destination(
                                true, 0, plate.charter().value(), "", fare, !onDebt && account < fare));
                    });
        } else {
            data.all().stream()
                    .filter(plate -> OutpostAccess.mayUse(server, viewer, plate.charter()))
                    .sorted(Comparator.comparing(
                                    (PadData.Plate plate) -> !plate.charter().equals(viewer))
                            .thenComparingInt(PadData.Plate::layer))
                    .forEach(plate -> {
                        long fare = fare(server, plate, mass).dollars();
                        String name = plate.charter().equals(viewer)
                                ? ""
                                : Charters.readableFind(server, plate.charter())
                                        .map(Charter::name)
                                        .orElse("");
                        destinations.add(new PadView.Destination(
                                false, plate.layer(), plate.charter().value(), name, fare, account < fare));
                    });
        }
        // What a rider carries does not grey the rows: the press is what tells each holder what to stow.
        Optional<String> blocked = travellerRefusal(player, pos)
                .filter(wrong -> wrong.holders().isEmpty())
                .map(Refusal::key);
        return new PadView(true, departing, destinations, blocked, serial, aboard, desk);
    }

    private static Price fare(MinecraftServer server, PadData.Plate plate, int mass) {
        ServerLevel level = server.getLevel(plate.dimension());
        return level == null
                ? PadPrices.TRIP.price(0)
                : PadFare.of(Depth.of(level, plate.pos().getY()), mass);
    }

    /** The players who go with {@code traveller}: the pilot and passengers of a pod, or the person on foot. */
    static Stream<ServerPlayer> riders(Entity traveller) {
        return traveller
                .getSelfAndPassengers()
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast);
    }

    private static int mass(Entity traveller) {
        return traveller instanceof PodEntity pod
                ? PadFare.pod(pod.chassis().seats(), pod.getPassengers().size())
                : PadFare.onFoot();
    }

    /** The plate of the hall that the terminal at {@code pos} of {@code layer} stands in. */
    private static Optional<PadData.Plate> homePlate(OutpostData outposts, PadData data, int layer, BlockPos pos) {
        return outposts.containing(layer, pos).flatMap(hall -> data.of(hall.charter(), hall.layer()));
    }

    /**
     * Why the traveller cannot go.
     *
     * @param key    the end of its {@code message.deepcharter.pad} key
     * @param holders the riders who carry something mined, for {@code carries}
     */
    private record Refusal(String key, List<ServerPlayer> holders) {
        private static Refusal of(String key) {
            return new Refusal(key, List.of());
        }
    }

    /**
     * What is wrong with how {@code player} stands at the terminal at {@code pos}: their seat, their pod and what
     * anyone aboard carries. Changes nothing.
     */
    private static Optional<Refusal> travellerRefusal(ServerPlayer player, BlockPos pos) {
        Optional<PodEntity> pod = Optional.empty();
        if (player.getVehicle() != null) {
            if (!(player.getVehicle() instanceof PodEntity seated)) {
                return Optional.of(Refusal.of("dismount"));
            }
            if (seated.getControllingPassenger() != player) {
                return Optional.of(Refusal.of("not_pilot"));
            }
            if (!Terminals.isParkedAt(seated, pos)) {
                return Optional.of(Refusal.of("not_parked"));
            }
            pod = Optional.of(seated);
        }
        Optional<String> loaded = pod.flatMap(PadCargo::refusal);
        if (loaded.isPresent()) {
            return Optional.of(Refusal.of(loaded.get()));
        }
        Entity traveller = pod.<Entity>map(found -> found).orElse(player);
        List<ServerPlayer> holders = riders(traveller)
                .filter(rider -> PadCargo.firstMined(rider).isPresent())
                .toList();
        return holders.isEmpty() ? Optional.empty() : Optional.of(new Refusal("carries", holders));
    }

    /** A trip that may go now, or why it may not. */
    sealed interface Plan {
        /**
         * The trip is refused.
         *
         * @param line what says why not
         */
        record Refused(Component line) implements Plan {}

        /**
         * The trip may go.
         *
         * @param traveller  the pod or the person who goes
         * @param to         the level they arrive in
         * @param spot       where they arrive
         * @param fare       what it costs
         * @param viewer     the charter that pays
         * @param onDebt     the fare may go on the charter's debt
         * @param departFrom the plate the traveller stands on while the count runs, for a trip home
         */
        record Trip(
                Entity traveller,
                ServerLevel to,
                Vec3 spot,
                Price fare,
                CharterId viewer,
                boolean onDebt,
                Optional<PadData.Plate> departFrom)
                implements Plan {}
    }

    private static Plan refused(String key) {
        return new Plan.Refused(line(key));
    }

    private static Component line(String key) {
        return Component.translatable("message.deepcharter.pad." + key);
    }

    private static Component cannotPay(long fare) {
        return Component.translatable("message.deepcharter.pad.cannot_pay_fare", Money.format(fare));
    }

    /**
     * Presses a trip for {@code player}, and their pod with everyone aboard if they are its pilot, from the terminal at
     * {@code pos}: to Prosperity from an outpost, or from the town to the plate of {@code owner} in {@code layer}, at
     * the fare {@code shown} on the button. Empty when the count has begun ({@link PadCountdown}), or why not.
     */
    // test-seam: PadTest reads the refusal's own line, which the terminal only shows the player a tick later
    public static Optional<Component> send(
            ServerPlayer player, Optional<Charter> charter, BlockPos pos, int layer, UUID owner, OptionalLong shown) {
        return switch (plan(player, charter, pos, layer, owner, shown)) {
            case Plan.Refused refused -> Optional.of(refused.line());
            case Plan.Trip trip -> {
                // The charter is read again at the end: one who left it in between no longer travels on its money.
                PadCountdown.start(player, trip, () -> {
                    MinecraftServer server = player.level().getServer();
                    Optional<Charter> now = Charters.readableCharterOf(server, player.getUUID());
                    return plan(player, now, pos, layer, owner, shown);
                });
                yield Optional.empty();
            }
        };
    }

    /**
     * Everything that can refuse a trip. It moves and bills nothing: it closes what a rider has open, so that nothing
     * hides in a crafting grid, and forgets a plate that is gone.
     */
    private static Plan plan(
            ServerPlayer player, Optional<Charter> charter, BlockPos pos, int layer, UUID owner, OptionalLong shown) {
        ServerLevel from = player.level();
        MinecraftServer server = from.getServer();
        if (!Buildings.isAwake(server, Building.HOIST_HOUSE)) {
            return refused("dark");
        }
        PadData data = PadData.get(server);
        OutpostData outposts = OutpostData.get(server);
        if (!data.isReadable() || !outposts.isReadable()) {
            return refused("unreadable");
        }
        if (charter.isEmpty()) {
            return new Plan.Refused(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        CharterId viewer = charter.get().id();
        Entity traveller = player.getVehicle() instanceof PodEntity seated ? seated : player;
        riders(traveller)
                .filter(rider -> rider.containerMenu != rider.inventoryMenu)
                .toList()
                .forEach(ServerPlayer::closeContainer);

        OptionalInt here = outpostSide(from, pos);
        boolean home = here.isPresent();
        Optional<PadData.Plate> plate =
                home ? homePlate(outposts, data, here.getAsInt(), pos) : data.of(new CharterId(owner), layer);
        Optional<Refusal> wrong = travellerRefusal(player, pos);
        if (wrong.isPresent()) {
            if (!wrong.get().holders().isEmpty()) {
                tellHolders(player, traveller, wrong.get().holders());
            }
            return refused(wrong.get().key());
        }
        String gone = home ? "no_plate_home" : "no_plate";
        if (plate.isEmpty()) {
            return refused(gone);
        }
        if (!OutpostAccess.mayUse(server, viewer, plate.get().charter())) {
            return refused("closed");
        }
        ServerLevel outpost = server.getLevel(plate.get().dimension());
        if (outpost == null || !PadPlates.isThere(outpost, plate.get().pos())) {
            data.forget(plate.get().charter(), plate.get().layer());
            return refused(gone);
        }
        boolean inPod = traveller instanceof PodEntity;
        if (home && !onPlate(traveller, plate.get().pos())) {
            return refused(inPod ? "park_on_plate" : "stand_on_plate");
        }

        ServerLevel to = home ? server.overworld() : outpost;
        Optional<BlockPos> feet = home ? apron(server) : Optional.of(plate.get().pos());
        if (feet.isEmpty()) {
            return refused("no_town");
        }
        if (!traveller.canUsePortal(true) || !traveller.canTeleport(from, to)) {
            return refused("blocked");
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
            return refused(home ? "apron_full" : "no_room");
        }

        Price fare = fare(server, plate.get(), mass(traveller));
        if (shown.isPresent() && shown.getAsLong() != fare.dollars()) {
            return new Plan.Refused(
                    Component.translatable("message.deepcharter.pad.fare_changed", Money.format(fare.dollars())));
        }
        // A person with no pod has no other way home, so their fare home may go on the charter's debt.
        boolean onDebt = home && !inPod;
        if (!onDebt && charter.get().account() < fare.dollars()) {
            return new Plan.Refused(cannotPay(fare.dollars()));
        }
        return new Plan.Trip(traveller, to, spot.get(), fare, viewer, onDebt, home ? plate : Optional.empty());
    }

    /**
     * What the pads' page says for {@code refusal}: the refusal itself, but for mined goods it names the first holder
     * and what they carry, since the page covers the chat that the bar points to.
     */
    static Component pageLine(ServerPlayer player, Component refusal) {
        if (!refusal.equals(line("carries"))) {
            return refusal;
        }
        Entity traveller = player.getVehicle() instanceof PodEntity seated ? seated : player;
        List<ServerPlayer> holders = riders(traveller)
                .filter(rider -> PadCargo.firstMined(rider).isPresent())
                .toList();
        if (holders.isEmpty()) {
            return refusal;
        }
        boolean you = holders.contains(player);
        ServerPlayer first = you ? player : holders.getFirst();
        Component held = PadCargo.firstMined(first).orElseThrow().getHoverName();
        Component said = you
                ? Component.translatable("screen.deepcharter.pad.carries_you", held)
                : Component.translatable("screen.deepcharter.pad.carries_them", first.getDisplayName(), held);
        return holders.size() == 1
                ? said
                : Component.translatable("screen.deepcharter.pad.carries_more", said, holders.size() - 1);
    }

    /** Who carries what, to the one who pressed and everyone aboard, whose bar says to look in the chat. */
    private static void tellHolders(ServerPlayer presser, Entity traveller, List<ServerPlayer> holders) {
        MutableComponent names = Component.empty();
        for (int i = 0; i < holders.size(); i++) {
            ServerPlayer holder = holders.get(i);
            Component held = PadCargo.firstMined(holder).orElseThrow().getHoverName();
            names.append(i == 0 ? "" : ", ")
                    .append(holder.getDisplayName())
                    .append(" (")
                    .append(held)
                    .append(")");
        }
        Component line = Component.translatable("message.deepcharter.pad_carries_detail", names);
        Stream.concat(Stream.of(presser), riders(traveller))
                .distinct()
                .forEach(person -> person.sendSystemMessage(line));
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

    /**
     * Moves the traveller of a {@code trip} and then takes the fare: empty when they went, or why they did not, with
     * nothing billed. It runs in the server tick, so it never throws.
     */
    static Optional<Component> go(ServerPlayer presser, Plan.Trip trip) {
        Entity traveller = trip.traveller();
        ServerLevel to = trip.to();
        Vec3 spot = trip.spot();
        ServerLevel from = (ServerLevel) traveller.level();
        MinecraftServer server = from.getServer();
        Price price = trip.fare();
        long fare = price.dollars();
        // Read now: the account may have changed since the press.
        Optional<Charter> before = Charters.readableFind(server, trip.viewer());
        if (before.isEmpty()) {
            return Optional.of(line("unreadable"));
        }
        if (!trip.onDebt() && before.get().account() < fare) {
            return Optional.of(cannotPay(fare));
        }
        Vec3 departure = traveller.position();
        Optional<Entity> arrived = Teleports.arrive(traveller, to, spot);
        if (arrived.isEmpty()) {
            return Optional.of(line("blocked"));
        }
        Optional<CharterRefusal> unpaid = PlayLog.acting(
                presser,
                () -> trip.onDebt()
                        ? Charters.spendOnDebt(server, trip.viewer(), price)
                        : Charters.spend(server, trip.viewer(), price));
        unpaid.ifPresentOrElse(
                refusal -> LOGGER.error(
                        "A pad trip went unbilled: {} of {} was refused: {}", fare, trip.viewer(), refusal),
                () -> {
                    DebtNotices.tellBorrowed(server, presser, before.get(), "pad");
                });
        Teleports.sound(from, departure);
        Teleports.sound(to, spot);
        long billed = unpaid.isPresent() ? 0 : fare;
        riders(arrived.get()).toList().forEach(person -> {
            DeepestPoint.arrivedByPad(
                    person, Depth.of(to, BlockPos.containing(spot).getY()));
            person.sendOverlayMessage(Component.translatable("message.deepcharter.pad.arrived", Money.format(billed)));
        });
        return Optional.empty();
    }

    /** Where pods and people land in the town: the parking spot of the apron, in front of the fuel pump. */
    private static Optional<BlockPos> apron(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.FUEL_PUMP)
                .map(pump -> pump.relative(ColonyLayout.read(server).facing(ColonyAnchor.FUEL_PUMP), APRON_AHEAD));
    }
}
