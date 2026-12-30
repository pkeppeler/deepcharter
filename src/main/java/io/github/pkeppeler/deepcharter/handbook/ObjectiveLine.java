package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.SaleSplit;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.fuel.CarriedFuel;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.hangar.TowObjective;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairPrices;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The one line on screen that names the next thing a player can do (ADR 0208). It is worked out from the state the
 * player is in, not from a list of what was announced: {@link ObjectiveState} lists the states in the order they are
 * checked. Every fact about the player's Mole comes from their place in the hangar's records, from the pod when it is
 * loaded and from {@link ObjectiveMemory} when it is not.
 *
 * @param text   the line; a key it names is a keybind, which the client words
 * @param target where it is done, in the player's level; empty when it has no one place, or an arrow to it would
 *               point through rock
 * @param eighth the eighth of the compass the words name, 0 for north and then clockwise, for an arrow that says no
 *               more than they do; empty for a line that names none
 */
public record ObjectiveLine(Component text, Optional<BlockPos> target, Optional<Integer> eighth) {
    public ObjectiveLine(Component text, Optional<BlockPos> target) {
        this(text, target, Optional.empty());
    }

    private static final String KEY = "deepcharter.objective.";

    /** The lines that send a player drilling, which a tug cannot do. */
    private static final Set<String> DRILL_LINES = Set.of(
            "fuel_is_life.drill_down",
            "first_breach.breach_workings",
            "drill.there",
            "dig_ground",
            "earn",
            "wake.find",
            "wake.earn",
            "hopper.earn",
            "earn_debt",
            "wake.earn_debt",
            "hopper.earn_debt",
            "hopper.stone");

    /** This far under the colony's ground, in blocks, is below. */
    static final int BELOW = 8;

    /** A target this far above or below is named as up or down, so it is kept from below too. */
    public static final int LEVEL_REACH = 6;

    /** How far, in blocks, a pod is still beside the player. */
    private static final int BESIDE = 8;

    /** How far, in blocks, their Mole is still here. */
    private static final int HERE = 48;

    /** How near the middle of the dig yard, in blocks, is on the dig ground. */
    private static final int ON_THE_DIG_GROUND = 12;

    private static final float HALF_TANK = 0.5f;

    /** The state {@code player} is in and the line it gives, or none. */
    public record Verdict(ObjectiveState state, Optional<ObjectiveLine> line) {}

    /**
     * The line for {@code player}, or empty when there is nothing to say or the saved state cannot be read. Never
     * throws: it runs on a tick.
     */
    public static Optional<ObjectiveLine> of(MinecraftServer server, ServerPlayer player) {
        return decide(server, player).flatMap(Verdict::line);
    }

    /** As {@link #of}, with the state that decided it; empty while the saved state cannot be read. */
    public static Optional<Verdict> decide(MinecraftServer server, ServerPlayer player) {
        if (!Charters.isReadable(server)
                || HandbookProgress.readableData(server).isEmpty()) {
            return Optional.empty();
        }
        Facts facts = Facts.of(server, player);
        for (ObjectiveState state : ObjectiveState.values()) {
            Optional<Verdict> verdict = facts.check(state);
            if (verdict.isPresent()) {
                return verdict;
            }
        }
        return Optional.empty();
    }

    /** What the states read, gathered once. */
    private record Facts(
            MinecraftServer server,
            ServerPlayer player,
            Optional<Charter> charter,
            Set<Identifier> done,
            List<List<HandbookChapter.Entry>> chapters,
            Optional<PodEntity> riding,
            Optional<HangarData> hangar,
            Optional<HangarData.Slot> slot,
            Optional<PodEntity> mole,
            ObjectiveMemory memory) {

        static Facts of(MinecraftServer server, ServerPlayer player) {
            List<List<HandbookChapter.Entry>> chapters = HandbookChapters.all(server).stream()
                    .map(chapter -> chapter.value().directives())
                    .toList();
            Optional<HangarData> hangar = HangarData.readable(server);
            Optional<HangarData.Slot> slot = hangar.flatMap(data -> data.slotOf(player.getUUID()));
            return new Facts(
                    server,
                    player,
                    Charters.readableCharterOf(server, player.getUUID()),
                    HandbookProgress.completedFor(server, player.getUUID()),
                    chapters,
                    player.getVehicle() instanceof PodEntity pod ? Optional.of(pod) : Optional.empty(),
                    hangar,
                    slot,
                    slot.flatMap(found -> Hangar.podOf(server, found.pod())),
                    ObjectiveMemory.of(player));
        }

        /** The case of {@code state}: empty when the player is not in it. */
        Optional<Verdict> check(ObjectiveState state) {
            Optional<PodEntity> driven = riding.filter(pod -> pod.getControllingPassenger() == player);
            Optional<PodEntity> drivenDigger =
                    driven.filter(pod -> !pod.chassis().equals(Chassis.TUG));
            return switch (state) {
                case SPECTATOR -> when(state, player.isSpectator(), Optional.empty());
                case WALK ->
                    when(
                            state,
                            charter.isEmpty()
                                    && riding.isEmpty()
                                    && ObjectiveMemory.readable(player)
                                            .filter(kept -> !kept.walked())
                                            .isPresent(),
                            line(
                                    "welcome.walk",
                                    bound("key.forward"),
                                    bound("key.left"),
                                    bound("key.back"),
                                    bound("key.right")));
                case NO_CHARTER -> charter.isPresent() ? Optional.empty() : verdict(state, beforeCharter());
                case PASSENGER -> when(state, riding.isPresent() && driven.isEmpty(), Optional.empty());
                case TOW_STUCK -> stuckTow().flatMap(tow -> verdict(state, Optional.of(toStuckTow(tow))));
                // Both take a tow that lags for towed, or for one still to hook: its own state has the line.
                case TOW_JOB ->
                    TowObjective.of(server, player)
                            .filter(found -> stuckTow().isEmpty())
                            .flatMap(found -> verdict(state, Optional.of(at(found.text(), found.where()))));
                // What is on the cable goes home, whoever's it is and whatever pod tows it.
                case TOWING -> driven.flatMap(this::towedHome).flatMap(found -> verdict(state, Optional.of(found)));
                case TUG ->
                    driven.isPresent()
                                    && drivenDigger.isEmpty()
                                    && moleWrecked()
                                    && stuckTow().isEmpty()
                            ? verdict(state, Optional.of(tow()))
                            : Optional.empty();
                // On the road there is no coal to find: the hauler has fuel.
                case DRIVING_DRY ->
                    when(
                            state,
                            driven.filter(PodEntity::stranded).isPresent(),
                            switch (CarriedFuel.of(player)) {
                                case SOLID -> line("out_of_fuel_carried", bound("key.inventory"));
                                case CAN -> line("out_of_fuel_can", bound("key.sneak"));
                                case NONE ->
                                    line(
                                            road().isPresent()
                                                            && driven.filter(pod -> ownMole(pod.getUUID()))
                                                                    .isPresent()
                                                    ? "road.dry_aboard"
                                                    : "out_of_fuel");
                            });
                case DRIVING_LOW_CARRYING ->
                    when(
                            state,
                            below()
                                    && driven.filter(pod -> PodFuel.isLow(pod.fuel()))
                                            .isPresent()
                                    && carriesFuel(),
                            CarriedFuel.of(player) == CarriedFuel.SOLID
                                    ? line("low_fuel_carried", bound("key.inventory"))
                                    : line("low_fuel_can", bound("key.sneak")));
                case DRIVING_LOW ->
                    when(
                            state,
                            below()
                                    && driven.filter(pod -> PodFuel.isLow(pod.fuel()))
                                            .isPresent(),
                            line("low_fuel", bound("key.jump")));
                case DRIVING_HOLD_FULL ->
                    driven.filter(pod -> below() && holdFull(pod))
                            .flatMap(pod -> verdict(state, Optional.of(holdFullLine(pod))));
                case TUG_TO_MOLE ->
                    tugFreeToFetch(driven) && slot.isPresent() && (moleBelow() || !moleHere())
                            ? verdict(state, Optional.of(toTheMole()))
                            : Optional.empty();
                case DRIVING_NEVER_FLOWN ->
                    when(
                            state,
                            drivenDigger.isPresent() && !memory.flown(),
                            line("fuel_is_life.fly_mole", bound("key.jump")));
                case DRIVING_NEVER_DRILLED ->
                    drivenDigger.isPresent() && !memory.drilled() && done.contains(HandbookTriggers.DRILL_DOWN)
                            ? verdict(state, Optional.of(drill()))
                            : Optional.empty();
                case ROAD_HAULER, ROAD_FUEL, ROAD_BOARD, ROAD_DRILL, ROAD_FLY_OUT, ROAD_TOWN ->
                    road().filter(verdict -> verdict.state() == state);
                case REPAIR_IN_TOWN -> damagedInTown().flatMap(found -> verdict(state, Optional.of(found)));
                case LOW_IN_TOWN -> lowInTown().flatMap(found -> verdict(state, Optional.of(found)));
                case TUG_RESCUE ->
                    tugFreeToFetch(driven)
                            ? rescue().flatMap(found -> verdict(state, Optional.of(found)))
                            : Optional.empty();
                case FOOT_WRECK ->
                    riding.isEmpty() && moleWrecked() ? verdict(state, Optional.of(wreck())) : Optional.empty();
                case FOOT_RESCUE ->
                    riding.isEmpty()
                            ? hookOnFoot().flatMap(found -> verdict(state, Optional.of(found)))
                            : Optional.empty();
                case FOOT_DRY ->
                    riding.isEmpty()
                            ? mole.filter(PodEntity::stranded).flatMap(pod -> verdict(state, Optional.of(dry(pod))))
                            : Optional.empty();
                case FOOT_TUG_HOME ->
                    riding.isEmpty()
                            ? tugHome().flatMap(found -> verdict(state, Optional.of(found)))
                            : Optional.empty();
                case EMPTY_BAY ->
                    ProspectorTrail.isInBay(player)
                            ? trail().flatMap(hint -> verdict(state, Optional.of(toAnother("empty_bay", hint))))
                            : Optional.empty();
                case CRAWLER_BELOW ->
                    inCrawlersLayer()
                            ? toCrawler().flatMap(found -> verdict(state, Optional.of(found)))
                            : Optional.empty();
                case CREW_POD ->
                    riding.isEmpty() && !onTownStreets() && (slot.isEmpty() || !moleHere())
                            ? crewPod().flatMap(pod -> verdict(state, Optional.of(boardCrewPod(pod))))
                            : Optional.empty();
                case FOOT_NO_MOLE ->
                    riding.isEmpty()
                                    && hangar.isPresent()
                                    && slot.isEmpty()
                                    && done.contains(HandbookTriggers.BOARD_MOLE)
                            ? verdict(state, Optional.of(noMole()))
                            : Optional.empty();
                case FOOT_MOLE_AWAY ->
                    riding.isEmpty() && slot.isPresent() && !moleHere()
                            ? verdict(state, Optional.of(away()))
                            : Optional.empty();
                case BUILDING_FUSE -> carriedFuse().flatMap(found -> verdict(state, Optional.of(found)));
                case BARE_MOLE -> bareMole().flatMap(found -> verdict(state, Optional.of(found)));
                case OPEN_STEP -> openStep().flatMap(found -> verdict(state, Optional.of(found)));
                case NEXT_PROSPECTOR ->
                    trail().flatMap(hint -> verdict(state, Optional.of(toAnother("next_prospector", hint))));
                case NEXT_CRAWLER -> toCrawler().flatMap(found -> verdict(state, Optional.of(found)));
                case LATE_START ->
                    LaterStart.goal(server, player.getUUID())
                            .flatMap(goal -> verdict(
                                    state,
                                    Optional.of(at(
                                            key("late_start." + goal.key()),
                                            GlobalPos.of(Level.OVERWORLD, goal.mouth())))));
                case NOTHING -> verdict(state, Optional.empty());
            };
        }

        /** The way to another Prospector, for a player whose crew needs one and knows that 0002 is gone. */
        private Optional<ProspectorTrail.Hint> trail() {
            return ProspectorTrail.of(
                    player,
                    done.contains(HandbookTriggers.RESTORE_PROSPECTOR),
                    done.contains(HandbookTriggers.TOW_PROSPECTOR),
                    LaterStart.lacksProspector(server, player.getUUID()));
        }

        /** A direction, with an arrow no finer than the words, and a rough distance: the find stays theirs. */
        private static ObjectiveLine toAnother(String name, ProspectorTrail.Hint hint) {
            if (hint.way().isEmpty()) {
                return plain(key(name + ".farther"));
            }
            ProspectorTrail.Way way = hint.way().get();
            Component zone = Component.translatable(
                    way.zone().map(id -> id.toLanguageKey("biome")).orElse("deepcharter.compass.above_ground"));
            if (way.metres() == 0) {
                return plain(
                        switch (way.height()) {
                            case ABOVE -> key(name + ".near_above", zone);
                            case BELOW -> key(name + ".near_below", zone);
                            case LEVEL -> key(name + ".near", zone);
                        });
            }
            return new ObjectiveLine(
                    key(name, way.metres(), Component.translatable("deepcharter.compass." + way.point()), zone),
                    Optional.empty(),
                    Optional.of(way.eighth()));
        }

        private boolean inCrawlersLayer() {
            return LayerChain.layerAt(player.level(), player.getBlockY())
                    .filter(band -> band.layer() == Checkpoint.LAYER)
                    .isPresent();
        }

        /** The way to Roz's Crawler, as rough as her chalk has it, for whoever has read a pipe. */
        private Optional<ObjectiveLine> toCrawler() {
            // The locator says it better, in the same view.
            boolean read = riding.flatMap(WreckLocator::reading)
                    .filter(found -> found.found()
                            && found.whose() == WreckLocator.Whose.NOBODY
                            && found.chassis().equals(Optional.of(Chassis.CRAWLER.id())))
                    .isPresent();
            return read ? Optional.empty() : SiphonChalk.way(player).map(Facts::toCrawler);
        }

        private static ObjectiveLine toCrawler(ProspectorTrail.Way way) {
            if (way.metres() == 0) {
                return plain(
                        switch (way.height()) {
                            case ABOVE -> key("crawler.near.above");
                            case BELOW -> key("crawler.near.below");
                            case LEVEL -> key("crawler.near.level");
                        });
            }
            Component point = Component.translatable("deepcharter.compass." + way.point());
            Component line = switch (way.height()) {
                case ABOVE -> key("crawler.above", way.metres(), point);
                case BELOW -> key("crawler.below", way.metres(), point);
                case LEVEL -> key("crawler.level", way.metres(), point);
            };
            return new ObjectiveLine(line, Optional.empty(), Optional.of(way.eighth()));
        }

        private boolean ownMole(UUID pod) {
            return slot.filter(held -> held.pod().equals(pod)).isPresent();
        }

        /** Driving a tug that need not fill up first: one low on fuel in town would strand beside what it fetches. */
        private boolean tugFreeToFetch(Optional<PodEntity> driven) {
            return inTug() && driven.isPresent() && lowInTown().isEmpty();
        }

        private boolean landed() {
            return riding.filter(PodEntity::onGround).isPresent();
        }

        /** False while the saved power cannot be read: this runs on a tick, where nothing may throw. */
        private boolean townDark() {
            TownPower power = TownPower.get(server);
            return power.isReadable() && !power.powered();
        }

        private boolean townLit() {
            TownPower power = TownPower.get(server);
            return power.isReadable() && power.powered();
        }

        /** The road's step for a player on the way from the motor pool to the lit town, if they are one. */
        private Optional<Verdict> road() {
            // In a layer the hold and the tank matter first; the old shaft's pit is no layer.
            if (LayerChain.layerAt(player.level(), player.getBlockY()).isPresent()) {
                return Optional.empty();
            }
            // A Mole due to a player by the hangar is issued there, so only one from the pool keeps them on the road.
            if (!SpareFuel.headsForThePool(server, player) || (!SpareFuel.onTheRoad(player) && byTheHangar())) {
                return Optional.empty();
            }
            return HaulRoad.of(server).flatMap(road -> roadStep(road, mole));
        }

        private boolean byTheHangar() {
            double reach = HangarTuning.DEFAULT.deliveryRadius();
            return player.level().dimension() == Level.OVERWORLD
                    && Colony.anchor(server, ColonyAnchor.HANGAR)
                            .filter(anchor -> horizontal(anchor) <= reach)
                            .isPresent();
        }

        private Optional<Verdict> roadStep(HaulRoad road, Optional<PodEntity> pod) {
            boolean dark = townDark();
            boolean wrecked = moleWrecked();
            // Once the town is lit the hangar brings a wreck back.
            if (wrecked && !dark) {
                return Optional.empty();
            }
            // On foot in the dark town, whatever became of the Mole: the fuse.
            if (riding.isEmpty() && dark && playerInColony()) {
                return verdict(ObjectiveState.ROAD_TOWN, Optional.of(fuse()));
            }
            if (wrecked) {
                return verdict(ObjectiveState.ROAD_TOWN, Optional.of(at(key("road.wrecked"), ObjectivePlace.BREAKER)));
            }
            boolean fuelled = SpareFuel.fuelled(player)
                    || pod.filter(found -> found.fuel() > HangarTuning.DEFAULT.motorPoolFuel())
                            .isPresent();
            boolean dry = riding.isEmpty() && pod.map(PodEntity::stranded).orElseGet(() -> SpareFuel.dry(player));
            if (!fuelled || dry) {
                if (!FuelCan.carriesFuel(player)) {
                    return verdict(
                            ObjectiveState.ROAD_HAULER,
                            Optional.of(atRoad(
                                    key("road.hauler", use()), road.hauler().pos())));
                }
                ObjectiveLine pour = riding.isPresent()
                        ? plain(key("road.get_out", bound("key.sneak")))
                        : at(
                                key("road.fuel", use()),
                                molePosition()
                                        .orElse(GlobalPos.of(
                                                Level.OVERWORLD,
                                                road.stalls().getFirst().pos())));
                return verdict(ObjectiveState.ROAD_FUEL, Optional.of(pour));
            }
            if (riding.isEmpty()) {
                return verdict(
                        ObjectiveState.ROAD_BOARD,
                        Optional.of(at(key("meet_the_mole.board_mole", use()), ObjectivePlace.MOLE)));
            }
            PodEntity ridden = riding.orElseThrow();
            BlockPos shaft = road.shaft();
            boolean inPit = ridden.getY() < shaft.getY() - 1;
            if (!SpareFuel.pastTheShaft(player)) {
                long carried = carried();
                long more = moreToSell(bill(ridden));
                if (more > 0 && !veinEmpty(road)) {
                    // Once there is ore aboard, the two figures: the dig has counted, and is not yet enough.
                    Component words = carried > 0
                            ? Component.translatable(
                                    inDebt()
                                            ? "deepcharter.objective.road.dig_more_debt"
                                            : "deepcharter.objective.road.dig_more",
                                    Money.format(carried),
                                    Money.format(carried + more),
                                    bound("key.sprint"))
                            : key("road.drill", bound("key.sprint"));
                    ObjectiveLine drill = inPit ? plain(words) : atRoad(words, shaft);
                    return verdict(ObjectiveState.ROAD_DRILL, Optional.of(drill));
                }
                if (inPit) {
                    return verdict(ObjectiveState.ROAD_FLY_OUT, line("road.fly_out", bound("key.jump")));
                }
            }
            return verdict(ObjectiveState.ROAD_TOWN, Optional.of(toTown(ridden)));
        }

        /** The drive home, and at a dark town's gate the fuse. */
        private ObjectiveLine toTown(PodEntity pod) {
            if (townLit()) {
                // Close by the pad but not on it is no longer a drive to the east.
                return byThePad(pod)
                        ? at(key("road.onto_pad"), ObjectivePlace.TOWN)
                        : at(key("road.drive"), ObjectivePlace.ORE_PROCESSOR);
            }
            if (!inColony(pod)) {
                return at(key("road.drive"), ObjectivePlace.BREAKER);
            }
            return fuse();
        }

        private ObjectiveLine fuse() {
            boolean has = player.getInventory().contains(stack -> stack.is(TownFuse.ITEM));
            ObjectivePlace place = has ? ObjectivePlace.BREAKER : ObjectivePlace.FUSE_RACK;
            // A seat is not always within reach of the box or the breaker, and getting out in flight drops the pilot.
            if (riding.isPresent()) {
                if (landed()) {
                    return at(key(has ? "road.out_to_fit" : "road.out_to_take", bound("key.sneak")), place);
                }
                String words = has ? "road.land_to_fit" : "road.land_to_take";
                return at(key(words, bound("key.jump"), bound("key.sneak")), place);
            }
            return at(key(has ? "back_online.power_town" : "fuse.take", use()), place);
        }

        /** Whether {@code pod} stands within {@value #HERE} blocks of the town's pad. */
        private boolean byThePad(PodEntity pod) {
            double reach = ColonyTuning.DEFAULT.padSize() / 2.0 + HERE;
            return Colony.placed(server)
                    .filter(colony -> Math.abs(pod.getX() - colony.center().getX()) <= reach
                            && Math.abs(pod.getZ() - colony.center().getZ()) <= reach)
                    .isPresent();
        }

        /** In the colony and not in the ground under it. */
        private boolean onTownStreets() {
            return playerInColony()
                    && Colony.placed(server)
                            .filter(colony -> player.getY() >= colony.groundY() - 1)
                            .isPresent();
        }

        private boolean playerInColony() {
            int half = ColonyTuning.DEFAULT.padSize() / 2;
            return player.level().dimension() == Level.OVERWORLD
                    && Colony.placed(server)
                            .filter(colony -> Math.abs(player.getX()
                                                    - colony.center().getX())
                                            <= half
                                    && Math.abs(player.getZ() - colony.center().getZ()) <= half)
                            .isPresent();
        }

        private ObjectiveLine atRoad(Component words, BlockPos pos) {
            return at(words, GlobalPos.of(Level.OVERWORLD, pos));
        }

        /** What the first haul has to pay: the hull, a tank of fuel and the scanner. */
        private long bill(PodEntity pod) {
            long mend = RepairPrices.mending(pod.maxHull() - pod.hull());
            long fill = (long) Math.ceil(PodStats.of(pod).tankLitres()) * FuelPrices.litre();
            return mend + fill + UpgradePrices.listed(ComponentTrack.SCANNER, 1);
        }

        /** Whether no ore is left under the old shaft; false while the vein is not loaded. */
        private boolean veinEmpty(HaulRoad road) {
            ServerLevel level = server.overworld();
            // Every block's chunk, since the box may lie over more than one.
            return BlockPos.betweenClosedStream(road.veinBox())
                    .allMatch(pos -> LoadedBlocks.isLoaded(level, pos)
                            && OreRegistry.typeOf(level.getBlockState(pos).getBlock())
                                    .isEmpty());
        }

        private static Optional<Verdict> verdict(ObjectiveState state, Optional<ObjectiveLine> line) {
            return Optional.of(new Verdict(state, line));
        }

        private static Optional<Verdict> when(ObjectiveState state, boolean holds, Optional<ObjectiveLine> line) {
            return holds ? verdict(state, line) : Optional.empty();
        }

        private static Optional<ObjectiveLine> line(String name, Object... args) {
            return Optional.of(plain(key(name, args)));
        }

        /** A line with no place. */
        private static ObjectiveLine plain(Component words) {
            return new ObjectiveLine(words, Optional.empty());
        }

        /** The steps a player takes before they sign on, then signing on. */
        private Optional<ObjectiveLine> beforeCharter() {
            Set<Identifier> alone = HandbookProgress.readablePersonal(server)
                    .map(personal -> personal.directives(player.getUUID()))
                    .orElse(Set.of());
            List<HandbookChapter.Entry> steps =
                    chapters.stream().flatMap(List::stream).toList();
            return steps.stream()
                    .filter(entry -> entry.beforeCharter() && !alone.contains(entry.id()))
                    .findFirst()
                    .or(() -> steps.stream()
                            .filter(entry -> entry.id().equals(HandbookProgress.JOIN_CHARTER))
                            .findFirst())
                    .map(this::worded);
        }

        private boolean below() {
            return below(player.level(), player.getBlockY());
        }

        private boolean below(Level level, int y) {
            if (LayerChain.layerAt(level, y).isPresent()) {
                return true;
            }
            return level.dimension() == Level.OVERWORLD
                    && Colony.placed(server)
                            .filter(colony -> y < colony.groundY() - BELOW)
                            .isPresent();
        }

        private static boolean holdFull(PodEntity pod) {
            int slots = PodStats.of(pod).cargoSlots();
            return slots > 0 && pod.cargoUsed() >= slots;
        }

        /** A full hold's line; one over its bay's size (#2267) says how many stacks to sell before it takes more. */
        private static ObjectiveLine holdFullLine(PodEntity pod) {
            int slots = PodStats.of(pod).cargoSlots();
            int used = pod.cargoUsed();
            return PodCargo.isOver(used, slots)
                    ? plain(key("hold_over", slots, used, PodCargo.toGo(used, slots)))
                    : plain(key("hold_full"));
        }

        /**
         * The pod they ride, or their Mole within {@code within} blocks of them, when it is in the colony, no wreck and
         * not dry: a dry pod cannot drive to a pump or the repair station.
         */
        private Optional<PodEntity> inTown(int within) {
            return riding.or(() ->
                            mole.filter(found -> found.level() == player.level() && found.distanceTo(player) <= within))
                    .filter(found -> !wrecked(found) && !found.stranded())
                    .filter(this::inColony);
        }

        private static boolean underHalfTank(PodEntity pod) {
            return pod.fuel() < HALF_TANK * PodTuning.DEFAULT.shell().fullFuel();
        }

        /** Below half a tank in town: fill up, or sell first when the account cannot pay for a litre. */
        private Optional<ObjectiveLine> lowInTown() {
            if (inTown(BESIDE).filter(Facts::underHalfTank).isEmpty()) {
                return Optional.empty();
            }
            if (charter.orElseThrow().account() >= FuelPrices.litre()) {
                return Optional.of(at(key("fuel_is_life.refuel_mole", use()), ObjectivePlace.FUEL_PUMP));
            }
            return carried() > 0 ? Optional.of(sell()) : Optional.empty();
        }

        /** A damaged hull in town: sell what is carried, then repair what the account can pay a point of. */
        private Optional<ObjectiveLine> damagedInTown() {
            if (inTown(HERE).filter(pod -> pod.hull() < pod.maxHull()).isEmpty()) {
                return Optional.empty();
            }
            if (carried() > 0) {
                return Optional.of(sell());
            }
            return charter.orElseThrow().account() >= RepairPrices.hullPoint()
                    ? Optional.of(at(key("staying_safe.repair_hull", use()), ObjectivePlace.REPAIR_STATION))
                    : Optional.empty();
        }

        private ObjectiveLine sell() {
            return at(key("every_sale_counts.sell_ore", use()), ObjectivePlace.ORE_PROCESSOR);
        }

        private boolean moleWrecked() {
            return slot.filter(HangarData.Slot::wrecked).isPresent();
        }

        private boolean wrecked(PodEntity pod) {
            return slot.filter(HangarData.Slot::wrecked)
                    .filter(found -> found.pod().equals(pod.getUUID()))
                    .isPresent();
        }

        private boolean inColony(PodEntity pod) {
            return Colony.placed(server)
                    .filter(colony -> HandbookTriggers.inColony(pod, colony))
                    .isPresent();
        }

        /** Where their Mole is: the pod when it is loaded, else where it was last seen. */
        private Optional<GlobalPos> molePosition() {
            // A wreck's place is the one its marker shows, which a tow by someone else moves and the memory misses.
            Optional<GlobalPos> wreck =
                    slot.filter(HangarData.Slot::wrecked).flatMap(held -> Hangar.wreckPosition(server, held.pod()));
            return mole.flatMap(Facts::positionOf).or(() -> wreck).or(memory::moleAt);
        }

        private boolean moleHere() {
            Optional<GlobalPos> where = molePosition();
            if (where.isEmpty() || where.get().dimension() != player.level().dimension()) {
                return false;
            }
            BlockPos pos = where.get().pos();
            if (!below() && below(player.level(), pos.getY())) {
                return false;
            }
            if (pos.closerThan(player.blockPosition(), HERE)) {
                return true;
            }
            // Anywhere in town is here for someone in town.
            return !below()
                    && mole.filter(this::inColony).isPresent()
                    && Colony.placed(server)
                            .filter(colony -> Math.abs(player.getBlockX()
                                                    - colony.center().getX())
                                            <= HERE
                                    && Math.abs(player.getBlockZ()
                                                    - colony.center().getZ())
                                            <= HERE)
                            .isPresent();
        }

        private ObjectiveLine away() {
            Optional<GlobalPos> where = molePosition();
            if (where.isEmpty()) {
                return plain(key("mole.field"));
            }
            Level level = server.getLevel(where.get().dimension());
            BlockPos pos = where.get().pos();
            if (level != null && below(level, pos.getY())) {
                if (Hangar.allTugsDry(server, player)) {
                    return at(key("mole.tug_dry"), ObjectivePlace.HANGAR);
                }
                String words = tugOut().isPresent() ? "mole.down_tug" : "mole.down";
                return plain(key(words, Math.max(1, depthUnderGround(level, pos))));
            }
            return at(key(inTownColumn(where.get()) ? "mole.town" : "mole.field"), where.get());
        }

        /** Whether {@code where} is on the town's pad, at whatever height. */
        private boolean inTownColumn(GlobalPos where) {
            int half = ColonyTuning.DEFAULT.padSize() / 2;
            BlockPos pos = where.pos();
            return where.dimension() == Level.OVERWORLD
                    && Colony.placed(server)
                            .filter(colony -> Math.abs(
                                                    pos.getX() - colony.center().getX())
                                            <= half
                                    && Math.abs(pos.getZ() - colony.center().getZ()) <= half)
                            .isPresent();
        }

        /** How far under the colony's ground {@code pos} is, in blocks. */
        private int depthUnderGround(Level level, BlockPos pos) {
            return Colony.placed(server)
                    .map(colony -> Depth.of(level, pos.getY()) - Depth.of(server.overworld(), colony.groundY()))
                    .orElse(Depth.of(level, pos.getY()));
        }

        /** The fuse of a shut building in their pack, once they are up in a town with power. */
        private Optional<ObjectiveLine> carriedFuse() {
            if (below() || !townLit()) {
                return Optional.empty();
            }
            return Arrays.stream(Building.values())
                    .filter(building -> Buildings.stands(server, building) && !Buildings.isAwake(server, building))
                    .filter(this::carries)
                    .findFirst()
                    .map(this::putFuse);
        }

        private boolean carries(Building building) {
            return player.getInventory().contains(stack -> stack.is(building.fuse()));
        }

        private ObjectiveLine putFuse(Building building) {
            // A seat is not always within reach of the breaker, and getting out in flight drops the pilot.
            // Below ground nobody is told to leave their pod: this line may be all that is left to do down there.
            Component words = riding.filter(pod -> !below())
                    .map(pod -> key(
                            pod.onGround() ? "wake.out_to_fit" : "wake.land_to_fit",
                            bound("key.sneak"),
                            building.title()))
                    .orElseGet(() -> key("wake.put", building.title(), use()));
            return at(words, surface(TownLights.breaker(server, building)));
        }

        /**
         * A crew shares the handbook but not the scanner: a member whose own Mole has none, once the crew has ticked
         * the step, is walked through buying one (#2284). A tug cannot drill, so its pilot is left alone.
         */
        private Optional<ObjectiveLine> bareMole() {
            boolean bare = mole.filter(found -> !wrecked(found))
                    .filter(found -> PodComponents.effectiveTier(found, ComponentTrack.SCANNER) == 0)
                    .isPresent();
            if (!bare
                    || inTug()
                    || !done.contains(HandbookTriggers.INSTALL_SCANNER)
                    // This Mole has had one, so its pilot took it out: to a bigger pod, or on purpose.
                    || memory.scannedMole().equals(mole.map(PodEntity::getUUID))) {
                return Optional.empty();
            }
            long price = UpgradePrices.listed(ComponentTrack.SCANNER, 1);
            long account = charter.orElseThrow().account();
            boolean down = riding.isPresent() && below();
            if (account >= price) {
                return Optional.of(
                        down
                                ? plain(key("way_up_buy", bound("key.jump")))
                                : bringTheMole()
                                        .orElseGet(
                                                () -> at(key("scanner.buy", use()), ObjectivePlace.UPGRADE_TERMINAL)));
            }
            long more = moreToSell(price - account);
            if (down && more == 0) {
                return Optional.of(plain(key("way_up", bound("key.jump"))));
            }
            if (!down && carried() > 0) {
                return Optional.of(sell());
            }
            return Optional.of(plain(Component.translatable(
                    inDebt() ? "deepcharter.objective.scanner.earn_debt" : "deepcharter.objective.scanner.earn",
                    Money.format(more))));
        }

        /**
         * Their dry Mole. In the bay it cannot drive to the pump, so it is filled by hand where it stands; anywhere
         * else it needs fuel brought, or a tow.
         */
        private ObjectiveLine dry(PodEntity pod) {
            GlobalPos at = GlobalPos.of(pod.level().dimension(), pod.blockPosition());
            if (!Hangar.inBay(server, pod)) {
                // Hanging on their own tug already: getting back in is what is left.
                Optional<PodEntity> carrier = PodTowing.tower(pod)
                        .filter(tug -> hangar.flatMap(data -> data.tug(tug.getUUID()))
                                .filter(held -> held.player().equals(player.getUUID()))
                                .isPresent());
                if (carrier.isPresent()) {
                    return at(key("wreck.board", use()), positionOf(carrier.get()));
                }
                // The cable's own rule: a tug takes no dry pod too heavy to climb, nor one with a pod on its cable.
                if (PodLoad.of(pod).cannotClimb()) {
                    return at(key("dry.heavy"), at);
                }
                // The hangar is dead until the town has power.
                if (townDark() || PodTowing.isTowing(pod)) {
                    return at(key("dry.fuel"), at);
                }
                if (tugMayFly()) {
                    return at(key("dry.away_tug"), at);
                }
                return at(
                        freeTug()
                                ? key("dry.away_free")
                                : Component.translatable(
                                        "deepcharter.objective.dry.away", Money.format(HangarPrices.tug())),
                        at);
            }
            if (carriesFuel()) {
                return at(key("dry.hand", use()), at);
            }
            // The pump cannot reach the bay. Its can does, for one who has it or can buy it with a litre to put in.
            boolean hasCan = FuelCan.carriesReadableOne(player);
            long needed = FuelPrices.litre() + (hasCan ? 0 : Consumable.FUEL_CAN.price());
            return townLit() && charter.orElseThrow().account() >= needed
                    ? at(key(hasCan ? "dry.fill_can" : "dry.can"), ObjectivePlace.FUEL_PUMP)
                    : at(key("dry.bring"), at);
        }

        private boolean carriesFuel() {
            return CarriedFuel.of(player) != CarriedFuel.NONE;
        }

        /** The nearest pod of the charter's bigger than a Mole that is near, can move and has a seat free. */
        private Optional<PodEntity> crewPod() {
            return charter.flatMap(crew -> hangar.map(data -> data.held(crew.id()))).orElseGet(Set::of).stream()
                    .flatMap(id -> Hangar.podOf(server, id).stream())
                    .filter(pod -> !pod.chassis().equals(Chassis.MOLE)
                            && !pod.chassis().isTug()
                            && pod.level() == player.level()
                            && pod.distanceTo(player) <= HERE
                            && pod.getPassengers().size() < pod.chassis().seats()
                            && !Wrecks.isWreck(pod)
                            && !pod.stranded()
                            && !PodTowing.isTowed(pod))
                    .min(Comparator.comparingDouble(pod -> pod.distanceTo(player)));
        }

        /** Aboard {@code pod}. A tow cable in hand picks a pod for a hook instead, so it goes away first. */
        private ObjectiveLine boardCrewPod(PodEntity pod) {
            String words = PodTowing.clickPicks(player, pod) ? "crew_pod.board_cable" : "crew_pod.board";
            return at(key(words, pod.getType().getDescription(), use()), positionOf(pod));
        }

        private ObjectiveLine noMole() {
            return at(key("mole.get"), ObjectivePlace.HANGAR);
        }

        /** The way back for a wreck is the tow; writing it off is never suggested. */
        private ObjectiveLine wreck() {
            // The hangar is dead until the town has power.
            if (townDark()) {
                return at(key("road.wrecked"), ObjectivePlace.BREAKER);
            }
            if (byTheConsole()) {
                return at(key("wreck.restore"), ObjectivePlace.HANGAR);
            }
            if (Hangar.allTugsDry(server, player)) {
                return at(key("wreck.tug_dry"), ObjectivePlace.HANGAR);
            }
            Optional<HangarData.Tug> tug = tugOut();
            if (tug.isPresent()) {
                return hook(tug.get());
            }
            return at(
                    freeTug()
                            ? key("wreck.tow_free")
                            : Component.translatable(
                                    "deepcharter.objective.wreck.tow", Money.format(HangarPrices.tug())),
                    ObjectivePlace.HANGAR);
        }

        /** Whether their Mole lies where the hangar console restores it. */
        private boolean byTheConsole() {
            return byTheConsole(molePosition());
        }

        /** Whether a wreck last at {@code wreck} lies where the hangar console restores it. */
        private boolean byTheConsole(Optional<GlobalPos> wreck) {
            return wreck.filter(where -> Hangar.isByTheColonyConsole(server, where.dimension(), where.pos()))
                    .isPresent();
        }

        private boolean freeTug() {
            return charter.filter(found -> TowJob.owesTug(server, found.id())).isPresent();
        }

        /**
         * The chat line that sells a tug (#2269), when the line does too: a wreck away from a live console, with no tug
         * that may fly.
         */
        private Optional<Component> tugOffer() {
            if (charter.isEmpty() || !moleWrecked() || !townLit() || byTheConsole() || tugMayFly()) {
                return Optional.empty();
            }
            return Optional.of(
                    freeTug()
                            ? Component.translatable("deepcharter.wreck.tug_offer_free")
                            : Component.translatable("deepcharter.wreck.tug_offer", Money.format(HangarPrices.tug())));
        }

        /**
         * On foot with a tug out: hook it up where both it and the wreck are at hand, taking the cable from its hold
         * first if need be; else get back into it.
         */
        private ObjectiveLine hook(HangarData.Tug tug) {
            Optional<PodEntity> rig = Hangar.podOf(server, tug.pod());
            Optional<GlobalPos> wreck = molePosition();
            boolean towing = mole.filter(PodTowing::isTowing).isPresent();
            // At hand: the tug can hook the wreck, or reach what still tows something, and they are within a cable's
            // reach of one of the two.
            boolean atHand = mole.isPresent()
                    && rig.filter(pod -> towing
                                    ? pod.distanceTo(mole.get()) <= PodTowing.reach()
                                    : PodTowing.withinReach(pod, mole.get())
                                            && PodTowing.refusal(pod, mole.get())
                                                    .isEmpty())
                            .filter(pod -> player.level() == pod.level()
                                    && mole.get().level() == pod.level()
                                    && (player.distanceTo(pod) <= PodTowing.reach()
                                            || player.distanceTo(mole.get()) <= PodTowing.reach()))
                            .isPresent();
            if (!atHand) {
                // With none to point to, one of theirs that is loaded is dry: the one to board is another.
                boolean dryBeside = Hangar.usefulTug(server, player).isEmpty()
                        && Hangar.nearestTug(server, player).isPresent();
                return dryBeside ? at(key("wreck.board_fuelled", use()), rig.flatMap(Facts::positionOf)) : board(rig);
            }
            return cableOnFoot(rig.orElseThrow(), towing ? "tug.unhook" : "wreck.hook_tug", wreck);
        }

        /** On foot with the cable: hook {@code name}'s two at {@code where}; without it, take it from {@code tug}. */
        private ObjectiveLine cableOnFoot(PodEntity tug, String name, Optional<GlobalPos> where) {
            if (hasCable()) {
                return at(key(name, use()), where);
            }
            return PodTug.hasCable(tug)
                    ? at(key("wreck.take_from_hold", bound("key.sneak"), use()), positionOf(tug))
                    : plain(key("wreck.no_cable"));
        }

        private boolean hasCable() {
            return player.getInventory().contains(stack -> stack.is(PodRegistry.TOW_CABLE));
        }

        private Optional<HangarData.Tug> tugOut() {
            return hangar.flatMap(data -> Hangar.usefulTug(server, player)
                    .flatMap(useful -> data.tug(useful.getUUID()))
                    // One out of the loaded world may still fly: it comes before any that is known to be dry.
                    .or(() -> data.tugsOf(player.getUUID()).stream()
                            .filter(tug -> Hangar.podOf(server, tug.pod()).isEmpty())
                            .findFirst())
                    .or(() -> data.tugOf(player.getUUID())));
        }

        /** Whether a tug of theirs is out that is not known to be dry. */
        private boolean tugMayFly() {
            return tugOut().isPresent() && !Hangar.allTugsDry(server, player);
        }

        /** Their Mole from the tug's seat: get out where a cable would reach it, else fly to it. */
        private ObjectiveLine toTheMole() {
            return moleInReach() ? getOutToHook() : away();
        }

        /** Out of the tug's seat, to work the cable: getting out in flight drops the pilot. */
        private ObjectiveLine getOutToHook() {
            return plain(key(landed() ? "wreck.get_out" : "wreck.land_get_out", bound("key.sneak")));
        }

        /** Whether their Mole is within a cable's reach of the pod they ride. */
        private boolean moleInReach() {
            return mole.filter(found -> found.level() == player.level()
                            && riding.orElseThrow().distanceTo(found) <= PodTowing.reach())
                    .isPresent();
        }

        private boolean inTug() {
            return riding.filter(pod -> pod.chassis().isTug()).isPresent();
        }

        private boolean moleBelow() {
            return molePosition()
                    .filter(where -> Optional.ofNullable(server.getLevel(where.dimension()))
                            .filter(level -> below(level, where.pos().getY()))
                            .isPresent())
                    .isPresent();
        }

        /** The way home for what is on the cable. */
        private ObjectiveLine home(boolean wreck) {
            String words = wreck ? "wreck.towing" : "tow.pod";
            return at(key(Hangar.colonyHasHatch(server) ? words + "_hatch" : words), ObjectivePlace.HANGAR);
        }

        /** The line for a pod with another on its cable, until that one is home. */
        private Optional<ObjectiveLine> towedHome(PodEntity tower) {
            List<PodEntity> towed = PodTowing.towed(tower);
            boolean wreck = towed.stream().anyMatch(Wrecks::isWreck);
            boolean away = towed.stream()
                    .anyMatch(pod -> Wrecks.isWreck(pod) ? !byTheConsole(positionOf(pod)) : !Hangar.inBay(server, pod));
            return away ? Optional.of(home(wreck)) : Optional.empty();
        }

        /**
         * The tow that lags behind the pod they drive, or, on foot, behind a tug of theirs, wherever they are and
         * whether it is loaded or not: the walk back to it is long. A dry tug fetches nothing, so on foot it is left to
         * the lines on fuel.
         */
        private Optional<PodTowing.FarTow> stuckTow() {
            if (riding.isPresent()) {
                return riding.filter(pod -> pod.getControllingPassenger() == player)
                        .flatMap(PodTowing::farTow);
            }
            return hangar.stream()
                    .flatMap(data -> data.tugsOf(player.getUUID()).stream())
                    .filter(tug -> Hangar.podOf(server, tug.pod())
                            .filter(PodEntity::stranded)
                            .isEmpty())
                    .flatMap(tug -> PodTowing.farTow(server, tug.pod()).stream())
                    .min(Comparator.comparingDouble(PodTowing.FarTow::blocks));
        }

        /**
         * The way to a tow that lags. Its arrow has the distance; where a level bore leaves none, the words have it,
         * from the player too.
         */
        private ObjectiveLine toStuckTow(PodTowing.FarTow tow) {
            ObjectiveLine line = at(key("tow.stuck", use()), tow.at());
            if (line.target().isPresent()
                    || tow.at().dimension() != player.level().dimension()) {
                return line;
            }
            double blocks =
                    player.position().distanceTo(Vec3.atBottomCenterOf(tow.at().pos()));
            return plain(key("tow.stuck_away", Math.round(blocks), use()));
        }

        /**
         * A tug of theirs that waited in the bay for its tow docks once somebody boards it: after the tow was freed on
         * foot, that is what is left to do. From its seat the next line says whether to dock it or fetch again.
         */
        private Optional<ObjectiveLine> tugHome() {
            return Hangar.loadedTugs(server, player).stream()
                    .filter(tug -> tug.level() == player.level()
                            && tug.distanceTo(player) <= HERE
                            && tug.getPassengers().isEmpty()
                            && PodTug.launched(tug)
                            && !PodTowing.isTowed(tug)
                            && !PodTowing.isTowing(tug)
                            && Hangar.inBay(server, tug))
                    .findFirst()
                    .map(tug -> board(Optional.of(tug)));
        }

        /**
         * Back into {@code tug}, theirs. With a tow cable in hand a click on one that tows nothing picks it for a hook
         * and boards nobody, so the cable goes away first.
         */
        private ObjectiveLine board(Optional<PodEntity> tug) {
            boolean picks = tug.filter(pod -> PodTowing.clickPicks(player, pod)).isPresent();
            return at(key(picks ? "wreck.board_cable" : "wreck.board", use()), tug.flatMap(Facts::positionOf));
        }

        /** In the tug's seat, which cannot work the cable: fly to the wreck, then get out and hook it. */
        private ObjectiveLine tow() {
            // A tug tows one pod: with another on the cable, that one goes home first.
            PodEntity tug = riding.orElseThrow();
            if (PodTowing.isTowing(tug)) {
                // With it home already, landing is all that is left.
                return towedHome(tug).orElseGet(() -> at(key("tug.land"), ObjectivePlace.HANGAR));
            }
            if (mole.filter(PodTowing::isTowed).isPresent()) {
                return home(true);
            }
            if (!moleInReach()) {
                return fly("wreck.fly", molePosition());
            }
            return cableFromTheSeat(mole.filter(PodTowing::isTowing).isPresent() ? outToUnhook() : getOutToHook());
        }

        /** Out of the seat to take off what a wreck still tows, which no tug can take it with. */
        private ObjectiveLine outToUnhook() {
            return plain(key(landed() ? "tug.unhook_out" : "tug.unhook_land", bound("key.sneak"), use()));
        }

        /** In a tug within a cable's reach of a pod: {@code then} with the cable, else take it from the hold first. */
        private ObjectiveLine cableFromTheSeat(ObjectiveLine then) {
            if (hasCable()) {
                return then;
            }
            return plain(
                    riding.filter(PodTug::hasCable).isPresent()
                            ? key("wreck.take_cable", bound("key.inventory"))
                            : key("wreck.no_cable"));
        }

        /** The way there from the tug's seat; on the ground it names the key that lifts off. */
        private ObjectiveLine fly(String name, Optional<GlobalPos> where) {
            return at(landed() ? key(name + "_ground", bound("key.jump")) : key(name), where);
        }

        private Optional<ObjectiveLine> openStep() {
            List<HandbookVisibility> visibility = HandbookVisibility.of(
                    chapters.stream()
                            .map(chapter -> chapter.stream()
                                    .map(HandbookChapter.Entry::id)
                                    .toList())
                            .toList(),
                    done);
            Optional<ObjectiveLine> inTownLater = Optional.empty();
            boolean open = false;
            for (int index = 0; index < chapters.size(); index++) {
                if (visibility.get(index) == HandbookVisibility.CLASSIFIED) {
                    break;
                }
                Optional<HandbookChapter.Entry> waiting = Optional.empty();
                for (HandbookChapter.Entry entry : chapters.get(index)) {
                    if (done.contains(entry.id())) {
                        continue;
                    }
                    open = true;
                    if (buildingFor(entry.id()).isPresent()) {
                        waiting = waiting.or(() -> Optional.of(entry));
                    }
                    if (applies(entry.id())) {
                        ObjectiveLine line = step(entry);
                        if (!(inTug() && drills(line))) {
                            return Optional.of(line);
                        }
                    }
                }
                // A step that waits for a building, money or stone: after the chapter's others, say how to get it.
                Optional<Wait> wait = waiting.flatMap(this::waitFor);
                if (wait.isPresent()) {
                    ObjectiveLine line = wait.get().line();
                    if (wait.get().inTown() && below()) {
                        inTownLater = inTownLater.or(() -> Optional.of(line));
                    } else if (!(inTug() && drills(line))) {
                        return Optional.of(line);
                    }
                }
            }
            // Nothing else can be done down here, so what waits in town is named after all.
            if (inTownLater.isPresent() || !open) {
                return inTownLater;
            }
            // An open step that cannot be done yet, such as lining with no lava near: dig on until it can.
            return Optional.of(meanwhile());
        }

        /** What to do while no open step can be done. */
        private ObjectiveLine meanwhile() {
            if (inTug()) {
                PodEntity tug = riding.orElseThrow();
                // Getting out of a tug in flight drops the pilot, and below ground leaves them there.
                return !below() && tug.onGround() && PodTowing.towed(tug).isEmpty()
                        ? plain(key("tug.get_out", bound("key.sneak")))
                        : at(key("tug.land"), ObjectivePlace.HANGAR);
            }
            // A full hold takes no more ore.
            return riding.or(() -> mole).filter(Facts::holdFull).isPresent() ? sell() : dig();
        }

        /**
         * A pod of the charter that needs a tow home: a wreck the console cannot restore where it lies, or a dry pod
         * out of the bay. A pod that is not loaded is not known to be dry (#2322), so only a Mole's wreck, which the
         * hangar records, is known then.
         */
        private record Stuck(UUID id, Optional<GlobalPos> where, Optional<PodEntity> pod, boolean wreck) {
            /** Whether a cable takes it: not while it tows a pod itself, nor a dry one too heavy to climb. */
            boolean hookable() {
                return !tows()
                        && (wreck
                                || pod.filter(found -> PodLoad.of(found).cannotClimb())
                                        .isEmpty());
            }

            boolean tows() {
                return pod.filter(PodTowing::isTowing).isPresent();
            }
        }

        /**
         * The pods that need a tow, but for those on a pod's cable already; those of {@code level} first, nearest
         * first.
         */
        private List<Stuck> stuck(Level level, Vec3 from) {
            // The tow job's wreck has that job's lines, for whoever is doing it (ADR 0214).
            Optional<UUID> jobWreck = charter.flatMap(crew -> TowJob.jobWreck(server, crew.id()));
            Set<UUID> wreckedMoles = charter.stream()
                    .flatMap(crew -> hangar.stream()
                            .flatMap(data -> data.state().moles().stream()
                                    .filter(found ->
                                            found.wrecked() && crew.roster().contains(found.player()))))
                    .map(HangarData.Slot::pod)
                    .collect(Collectors.toSet());
            Set<UUID> ids = new LinkedHashSet<>(wreckedMoles);
            charter.ifPresent(crew -> hangar.ifPresent(data -> data.held(crew.id()).stream()
                    .filter(id -> !data.state().condemned().contains(id))
                    .forEach(ids::add)));
            Comparator<Stuck> nearest = Comparator.<Stuck>comparingInt(found -> found.where()
                            .map(where -> where.dimension() == level.dimension() ? 0 : 1)
                            .orElse(2))
                    .thenComparingDouble(found -> found.where()
                            .map(where -> from.distanceToSqr(Vec3.atCenterOf(where.pos())))
                            .orElse(0.0));
            return ids.stream()
                    .filter(id -> !jobWreck.equals(Optional.of(id)))
                    .flatMap(id -> stuckPod(id, wreckedMoles.contains(id)).stream())
                    .sorted(nearest.thenComparing(Stuck::id))
                    .toList();
        }

        private Optional<Stuck> stuckPod(UUID id, boolean wreckedMole) {
            Optional<PodEntity> pod = Hangar.podOf(server, id);
            if (pod.isEmpty()) {
                return wreckedMole
                        ? Optional.of(new Stuck(id, Hangar.wreckPosition(server, id), pod, true))
                                .filter(found ->
                                        !byTheConsole(found.where()) && !PodTowing.isOnCable(server, found.id()))
                        : Optional.empty();
            }
            PodEntity found = pod.get();
            boolean wreck = Wrecks.isWreck(found);
            boolean needs = wreck ? !byTheConsole(positionOf(found)) : found.stranded() && !Hangar.inBay(server, found);
            return needs && !found.chassis().isTug() && !PodTowing.isOnCable(server, id)
                    ? Optional.of(new Stuck(id, positionOf(found), pod, wreck))
                    : Optional.empty();
        }

        private static Optional<GlobalPos> positionOf(PodEntity pod) {
            return Optional.of(GlobalPos.of(pod.level().dimension(), pod.blockPosition()));
        }

        /**
         * In a tug with nothing on its cable: the way to the pod to fetch, then the cable. With no pod a tug can take,
         * what gets one moving.
         */
        private Optional<ObjectiveLine> rescue() {
            PodEntity tug = riding.orElseThrow();
            if (PodTowing.isTowing(tug)) {
                return Optional.empty();
            }
            List<Stuck> out = stuck(tug.level(), tug.position());
            Optional<Stuck> next = out.stream().filter(Stuck::hookable).findFirst();
            if (next.isEmpty()) {
                return out.stream().findFirst().map(this::beyondATug);
            }
            Stuck found = next.get();
            if (found.pod()
                    .filter(pod -> pod.level() == tug.level() && tug.distanceTo(pod) <= PodTowing.reach())
                    .isPresent()) {
                return Optional.of(cableFromTheSeat(getOutToHook()));
            }
            String name = found.wreck() ? "tug.fetch" : ownMole(found.id()) ? "tug.fetch_mine" : "tug.fetch_dry";
            return Optional.of(fly(name, found.where()));
        }

        private ObjectiveLine beyondATug(Stuck found) {
            // A wreck takes no fuel; freeing what it tows lets a tug take both.
            if (found.wreck()) {
                PodEntity tug = riding.orElseThrow();
                return found.pod()
                                .filter(pod -> pod.level() == tug.level() && tug.distanceTo(pod) <= PodTowing.reach())
                                .isPresent()
                        ? cableFromTheSeat(outToUnhook())
                        : fly("tug.fetch", found.where());
            }
            String why = found.tows() ? "tug.towing" : "tug.heavy";
            return at(key(why + (ownMole(found.id()) ? "_mine" : "_dry")), found.where());
        }

        /**
         * Out of their tug at a pod to fetch: the cable on the tug and then on the pod, and once it is hooked, back
         * into the tug. Empty unless they are within a cable's reach of one of the two.
         */
        private Optional<ObjectiveLine> hookOnFoot() {
            Optional<PodEntity> useful =
                    Hangar.usefulTug(server, player).filter(found -> found.level() == player.level());
            if (useful.isEmpty()) {
                return Optional.empty();
            }
            PodEntity tug = useful.get();
            boolean atTug = player.distanceTo(tug) <= PodTowing.reach();
            List<PodEntity> towed = PodTowing.towed(tug);
            if (!towed.isEmpty()) {
                return atTug && towedHome(tug).isPresent()
                        ? Optional.of(at(key("wreck.board", use()), positionOf(tug)))
                        : Optional.empty();
            }
            return stuck(tug.level(), tug.position()).stream()
                    .filter(found -> found.pod()
                            .filter(pod -> pod.level() == tug.level()
                                    && ((found.wreck() && found.tows())
                                            ? tug.distanceTo(pod) <= PodTowing.reach()
                                            : PodTowing.withinReach(tug, pod)
                                                    && PodTowing.refusal(tug, pod)
                                                            .isEmpty())
                                    && (atTug || player.distanceTo(pod) <= PodTowing.reach()))
                            .isPresent())
                    .findFirst()
                    .map(found -> cableOnFoot(
                            tug,
                            !found.wreck() ? "wreck.hook_tug_pod" : found.tows() ? "tug.unhook" : "wreck.hook_tug",
                            found.where()));
        }

        /** What an open step waits for, and whether that is got in town. */
        private record Wait(ObjectiveLine line, boolean inTown) {}

        /** What stands between the player and {@code entry}, a step that needs a building. */
        private Optional<Wait> waitFor(HandbookChapter.Entry entry) {
            Building building = buildingFor(entry.id()).orElseThrow();
            if (!Buildings.isAwake(server, building)) {
                return Buildings.stands(server, building) ? wake(building) : Optional.empty();
            }
            // Sitting in a tug, it is their Mole that takes a hopper.
            Optional<PodEntity> pod =
                    riding.filter(found -> !found.chassis().isTug()).or(() -> mole);
            if (entry.id().equals(HandbookTriggers.FUSE_BRICK)) {
                if (pod.flatMap(PodLining::readable)
                        .filter(lining -> lining.spoil() >= PodLiningTuning.DEFAULT.spoilPerBrick())
                        .isPresent()) {
                    return Optional.of(new Wait(worded(entry), true));
                }
                if (pod.filter(found -> PodComponents.effectiveTier(found, ComponentTrack.SPOIL_HOPPER) > 0)
                        .isPresent()) {
                    return Optional.of(new Wait(plain(key("hopper.stone")), false));
                }
            }
            long price = UpgradePrices.listed(ComponentTrack.SPOIL_HOPPER, 1);
            if (charter.orElseThrow().account() >= price) {
                Component buy = key(name(HandbookTriggers.FIT_HOPPER), use());
                return Optional.of(new Wait(at(buy, ObjectivePlace.UPGRADE_TERMINAL), true));
            }
            return Optional.of(shortOf(
                    price,
                    more -> Component.translatable(
                            inDebt() ? "deepcharter.objective.hopper.earn_debt" : "deepcharter.objective.hopper.earn",
                            Money.format(more))));
        }

        /** The way to {@code price} the account is short of: sell what is carried when that pays it, else dig. */
        private Wait shortOf(long price, LongFunction<Component> earn) {
            long more = moreToSell(price - charter.orElseThrow().account());
            return more == 0 ? new Wait(sell(), true) : new Wait(plain(earn.apply(more)), false);
        }

        /** The next thing to do for {@code building}'s fuse: the same facts its door reads ({@link Buildings}). */
        private Optional<Wait> wake(Building building) {
            if (carries(building)) {
                return Optional.of(new Wait(putFuse(building), true));
            }
            if (FuseSale.forSale(player.level(), charter.orElseThrow(), building)) {
                if (charter.orElseThrow().account() < building.fusePrice()) {
                    return Optional.of(shortOf(
                            building.fusePrice(),
                            more -> Component.translatable(
                                    inDebt()
                                            ? "deepcharter.objective.wake.earn_debt"
                                            : "deepcharter.objective.wake.earn",
                                    Money.format(more),
                                    building.title())));
                }
                Component words = Component.translatable(
                        "deepcharter.objective.wake.buy", building.title(), Money.format(building.fusePrice()));
                return Optional.of(new Wait(at(words, ObjectivePlace.UPGRADE_TERMINAL), true));
            }
            return FuseFinds.where(building)
                    .filter(FuseFinds.Where.Dig.class::isInstance)
                    .map(FuseFinds.Where.Dig.class::cast)
                    .map(dig -> new Wait(plain(key("wake.find", building.title(), zoneName(dig))), false));
        }

        private static Component zoneName(FuseFinds.Where.Dig dig) {
            int zones = Zones.count(dig.layer());
            // A layer of one block a zone from y 0: its top block is the top zone.
            return Component.translatable(Zones.of(dig.layer(), 0, zones, zones - 1 - dig.zone())
                    .orElseThrow()
                    .id()
                    .toLanguageKey("biome"));
        }

        private static boolean drills(ObjectiveLine line) {
            return line.text().getContents() instanceof TranslatableContents words
                    && DRILL_LINES.contains(words.getKey().substring(KEY.length()));
        }

        /** Whether there is anything to do for this open step now. */
        private boolean applies(Identifier step) {
            // What is done at a terminal in town waits until they are up; another step may be done down here.
            if (HandbookTriggers.DONE_IN_TOWN.contains(step) && below()) {
                return false;
            }
            // Spoil is no use until the Brickworks can fuse it, and its processor has no button before then.
            if (buildingFor(step)
                    .filter(building -> !Buildings.isAwake(server, building))
                    .isPresent()) {
                return false;
            }
            Optional<PodEntity> pod = riding.or(() -> mole);
            if (step.equals(HandbookTriggers.FIT_HOPPER)) {
                return charter.orElseThrow().account() >= UpgradePrices.listed(ComponentTrack.SPOIL_HOPPER, 1);
            }
            if (step.equals(HandbookTriggers.REFUEL_MOLE)) {
                return pod.filter(Facts::underHalfTank).isPresent();
            }
            if (step.equals(HandbookTriggers.REPAIR_HULL)) {
                return pod.filter(found -> found.hull() < found.maxHull()).isPresent();
            }
            // Only spoil a hopper has put aboard can be fused.
            if (step.equals(HandbookTriggers.FUSE_BRICK)) {
                return pod.flatMap(PodLining::readable)
                        .filter(lining -> lining.spoil() >= PodLiningTuning.DEFAULT.spoilPerBrick())
                        .isPresent();
            }
            if (step.equals(HandbookTriggers.LINE_SLAB)) {
                // With the rack and the pack empty the line key only answers "no brick".
                return pod.filter(found -> ScanSlice.hasLava(new LoadedBlocks(found.level()), found))
                        .filter(found ->
                                Buildings.isAwake(server, Building.BRICKWORKS) || PodLining.hasBrick(found, player))
                        .isPresent();
            }
            return true;
        }

        private ObjectiveLine step(HandbookChapter.Entry entry) {
            Identifier step = entry.id();
            if (step.equals(HandbookTriggers.POWER_TOWN)
                    && !player.getInventory().contains(stack -> stack.is(TownFuse.ITEM))) {
                return at(key("fuse.take", use()), ObjectivePlace.FUSE_RACK);
            }
            if (HandbookTriggers.NEEDS_A_PROSPECTOR.contains(step)) {
                Optional<ProspectorTrail.Hint> hint = trail();
                if (hint.isPresent()) {
                    return toAnother("next_prospector", hint.get());
                }
            }
            if ((entry.aboard() || step.equals(HandbookTriggers.BOARD_MOLE)) && riding.isEmpty()) {
                return toMole();
            }
            if (step.equals(HandbookTriggers.SELL_ORE)
                    || step.equals(HandbookTriggers.BUY_COMPONENT)
                    || step.equals(HandbookTriggers.INSTALL_SCANNER)) {
                return money(entry);
            }
            if (step.equals(HandbookTriggers.DRILL_DOWN)) {
                return drill();
            }
            return worded(entry);
        }

        /** The line of a step as its chapter file words it, with the keys it names and the places it is done at. */
        private ObjectiveLine worded(HandbookChapter.Entry entry) {
            Component words = key(
                    name(entry.id()),
                    entry.keys().stream()
                            .map(mapping -> (Object) bound("key." + mapping))
                            .toArray());
            return at(
                    words,
                    entry.places().stream()
                            .map(this::position)
                            .flatMap(Optional::stream)
                            .findFirst());
        }

        private ObjectiveLine toMole() {
            if (hangar.isPresent() && slot.isEmpty()) {
                return noMole();
            }
            return at(key("meet_the_mole.board_mole", use()), ObjectivePlace.MOLE);
        }

        /** What a player with nothing to sell does: get to a Mole, and drill. */
        private ObjectiveLine dig() {
            return riding.isPresent() ? drill() : toMole();
        }

        /** The way down, with how far the ore still is: at the drill's speed it is minutes away. */
        private ObjectiveLine drill() {
            if (!below()) {
                Optional<GlobalPos> yard = position(ObjectivePlace.DIG_YARD);
                if (yard.isPresent()
                        && yard.get().dimension() == player.level().dimension()
                        && horizontal(yard.get().pos()) > ON_THE_DIG_GROUND) {
                    return at(key("dig_ground", bound("key.sprint")), yard.get());
                }
            }
            int toGo = LayerChain.topDepth(player.level(), 1) - Depth.of(player.level(), player.getBlockY());
            return plain(
                    toGo > 0
                            ? key("fuel_is_life.drill_down", bound("key.sprint"), toGo)
                            : key("drill.there", bound("key.sprint")));
        }

        private double horizontal(BlockPos pos) {
            return Math.hypot(pos.getX() + 0.5 - player.getX(), pos.getZ() + 0.5 - player.getZ());
        }

        /**
         * Selling and buying. A player below is sent up only for the first sale ever, or when what they carry pays for
         * the purchase; until then, more ore.
         */
        private ObjectiveLine money(HandbookChapter.Entry entry) {
            long price = UpgradePrices.listed(ComponentTrack.SCANNER, 1);
            long account = charter.orElseThrow().account();
            long carried = carried();
            boolean selling = entry.id().equals(HandbookTriggers.SELL_ORE);
            if (riding.isPresent() && below()) {
                if (!selling && account >= price) {
                    return plain(key("way_up_buy", bound("key.jump")));
                }
                long more = moreToSell(price - account);
                if (carried > 0 && (!done.contains(HandbookTriggers.SELL_ORE) || more == 0)) {
                    return plain(key("way_up", bound("key.jump")));
                }
                return selling ? drill() : plain(earn(more));
            }
            if (!selling && account >= price) {
                return bringTheMole().orElseGet(() -> worded(entry));
            }
            return carried > 0 ? sell() : dig();
        }

        /**
         * The terminal sells a part only to a parked pod, so a Mole that is not parked there comes first. Empty when it
         * is parked, or is not loaded to be judged.
         */
        private Optional<ObjectiveLine> bringTheMole() {
            Optional<BlockPos> terminal = Colony.anchor(server, ColonyAnchor.UPGRADE_TERMINAL);
            return mole.filter(found -> !wrecked(found))
                    .filter(found -> terminal.filter(pos -> !Terminals.isParkedAt(found, pos))
                            .isPresent())
                    .map(found -> {
                        boolean seated = riding.filter(found::equals).isPresent();
                        return seated
                                ? at(key("scanner.drive"), ObjectivePlace.UPGRADE_TERMINAL)
                                : at(key("scanner.fetch"), molePosition());
                    });
        }

        private Component earn(long more) {
            return Component.translatable(
                    inDebt() ? "deepcharter.objective.earn_debt" : "deepcharter.objective.earn", Money.format(more));
        }

        /** A sum still to earn is more than the price in debt, and its line says why. */
        private boolean inDebt() {
            return charter.filter(crew -> crew.debt() > 0).isPresent();
        }

        /** What the ore in the pack and in the hold they drive or own would sell for at the colony. */
        private long carried() {
            return packWorth() + holdWorth();
        }

        private long packWorth() {
            long total = 0;
            for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
                total += worth(stack);
            }
            return total;
        }

        private long holdWorth() {
            long total = 0;
            for (PodCargo.Entry entry :
                    riding.or(() -> mole).map(pod -> pod.cargo().entries()).orElse(List.of())) {
                total += worth(entry.stack());
            }
            return total;
        }

        /**
         * The least ore, at its price, still to be dug so that selling what is carried gains the account
         * {@code wanted} dollars; 0 when what is carried does. A debt takes its share of each sale first
         * ({@link SaleSplit}), and the hold and the pack are two sales.
         */
        private long moreToSell(long wanted) {
            long debt = charter.map(Charter::debt).orElse(0L);
            long inHold = holdWorth();
            long inPack = packWorth();
            long low = 0;
            long high = Math.max(0, wanted) + debt + 2;
            while (low < high) {
                long middle = low + (high - low) / 2;
                SaleSplit hold = SaleSplit.of(inHold + middle, debt);
                long gained = hold.toAccount()
                        + SaleSplit.of(inPack, hold.stillOwed()).toAccount();
                if (gained >= wanted) {
                    high = middle;
                } else {
                    low = middle + 1;
                }
            }
            return low;
        }

        private static long worth(ItemStack stack) {
            return OreRegistry.typeOf(stack)
                    .map(ore -> OutpostRates.colonyOrePrice(ore) * stack.getCount())
                    .orElse(0L);
        }

        private ObjectiveLine at(Component words, ObjectivePlace place) {
            return at(words, position(place));
        }

        private ObjectiveLine at(Component words, Optional<GlobalPos> where) {
            return where.map(found -> at(words, found)).orElseGet(() -> plain(words));
        }

        /** A line with its arrow, unless the arrow would point through rock: from below, at much the same height. */
        private ObjectiveLine at(Component words, GlobalPos where) {
            BlockPos pos = where.pos();
            boolean shown = where.dimension() == player.level().dimension()
                    && (!below() || Math.abs(pos.getY() - player.getBlockY()) > LEVEL_REACH);
            return new ObjectiveLine(words, shown ? Optional.of(pos) : Optional.empty());
        }

        private Optional<GlobalPos> position(ObjectivePlace place) {
            return switch (place) {
                // The road head's and, once lit, the town's: the nearer one.
                case CONTRACT_TERMINAL -> nearest(contractTerminals());
                case FUSE_RACK -> surface(TownLights.fuseRack(server));
                case BREAKER -> surface(TownLights.breaker(server));
                case MOLE -> molePosition();
                case DIG_YARD ->
                    surface(Colony.placed(server)
                            .flatMap(colony -> ObjectiveLines.digYard(server)
                                    .map(yard -> yard.middle(colony.center()).above())));
                case TOWN -> surface(Colony.placed(server).map(ColonySite.Placed::center));
                case ORE_PROCESSOR -> surface(Colony.anchor(server, ColonyAnchor.ORE_PROCESSOR));
                case UPGRADE_TERMINAL -> surface(Colony.anchor(server, ColonyAnchor.UPGRADE_TERMINAL));
                case FUEL_PUMP -> surface(Colony.anchor(server, ColonyAnchor.FUEL_PUMP));
                case REPAIR_STATION -> surface(Colony.anchor(server, ColonyAnchor.REPAIR_STATION));
                case HANGAR -> surface(Colony.anchor(server, ColonyAnchor.HANGAR));
            };
        }

        /** The contract terminals that work: the town's is dead while a town with a Haul Road is dark. */
        private List<BlockPos> contractTerminals() {
            Optional<BlockPos> road =
                    HaulRoad.of(server).map(found -> found.terminal().pos());
            Optional<BlockPos> town = road.isPresent() && townDark()
                    ? Optional.empty()
                    : Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL);
            return Stream.concat(town.stream(), road.stream()).toList();
        }

        private Optional<GlobalPos> nearest(List<BlockPos> candidates) {
            return surface(
                    candidates.stream().min(Comparator.comparingDouble(pos -> pos.distSqr(player.blockPosition()))));
        }

        private static Optional<GlobalPos> surface(Optional<BlockPos> pos) {
            return pos.map(found -> GlobalPos.of(Level.OVERWORLD, found));
        }
    }

    /** The chat line a player who respawns with a wrecked Mole is owed, if the line would send them for a tug. */
    static Optional<Component> tugOffer(MinecraftServer server, ServerPlayer player) {
        return Facts.of(server, player).tugOffer();
    }

    /** The building whose services {@code step} needs, if it needs one. */
    private static Optional<Building> buildingFor(Identifier step) {
        return step.equals(HandbookTriggers.FIT_HOPPER) || step.equals(HandbookTriggers.FUSE_BRICK)
                ? Optional.of(Building.BRICKWORKS)
                : Optional.empty();
    }

    /** The step's path under {@code handbook/}, dots for slashes: the end of its lang key. */
    private static String name(Identifier step) {
        return step.getPath().replaceFirst("^handbook/", "").replace('/', '.');
    }

    private static Component key(String name, Object... args) {
        return Component.translatable(KEY + name, args);
    }

    private static Component use() {
        return bound("key.use");
    }

    /** The key bound to {@code mapping}, which the client words for the player's binding. */
    private static Component bound(String mapping) {
        return Component.keybind(mapping);
    }
}
