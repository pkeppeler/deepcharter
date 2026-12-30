package io.github.pkeppeler.deepcharter.handbook;

import com.google.common.base.Suppliers;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionEvents;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Completes the directives of the chapters from what happens in the game, through {@link Directives#fire}. It listens
 * to the events of the features that own the deed, so no feature calls the handbook.
 *
 * <ul>
 *   <li>The fuse put in the breaker, a purchase at the pump, a sale at the processor and a purchase at the upgrade
 *       terminal complete the directive of that player, for the player's charter.</li>
 *   <li>The power is on for every charter at once, so a charter that began after that has no fuse to put in: {@link
 *       #creditPast} completes that directive of every online player whose charter has not done it.</li>
 *   <li>A Mole with a pilot is polled every {@link HandbookTuning#triggerPollTicks()} ticks: boarding, flying, ore in
 *       the bay of the pod its pilot drives (the first dive), and returning to the colony after that.</li>
 *   <li>A scanner or spoil hopper fitted from a unit ({@link UpgradeEvents#FITTED}) or bought ({@link
 *   UpgradeEvents#BOUGHT}), spoil fused into slag brick at the processor, a hull repaired at the repair station, the
 *   first breach crossed ({@link BreachEvents#CROSSED}) and a Prospector restored ({@link HangarEvents#RESTORED})
 *   complete the directive of the player who did it.</li>
 *   <li>A pod with a rider is polled on the same ticks for the lava loop ({@link PodLining}): it has a spoil hopper,
 *       and it has laid a slag brick, by hand or by its liner.</li>
 *   <li>A pod with a pilot who has a working scanner is polled on the same ticks, until its charter has found ore: the scanner's own
 *       slice, read from the chunks that are loaded, holds an ore. A towed Prospector is polled the same way: once it is in the
 *       colony, its tower's players tow it home.</li>
 *   <li>Every online player is polled on those ticks too ({@link #pollPlayer}) for what a place makes true: the Deep Claim, a
 *       Prospector wreck within {@link HandbookTuning#findProspectorBlocks()} blocks, and the floor of the Old Workings from a
 *       Prospector's seat.</li>
 * </ul>
 *
 * <p>Every callback here is on a gameplay path, so none of them throws: {@link Directives#fire} and
 * {@link HandbookProgress#completedFor} log unreadable saved data once and do nothing.
 */
public final class HandbookTriggers {
    static final Identifier POWER_TOWN = directive("back_online/power_town");
    static final Identifier BOARD_MOLE = directive("meet_the_mole/board_mole");
    static final Identifier REFUEL_MOLE = directive("fuel_is_life/refuel_mole");
    private static final Identifier FLY_MOLE = directive("fuel_is_life/fly_mole");
    /** Public: a charter that has dug is no new hand to Hal (#2203). */
    public static final Identifier DRILL_DOWN = directive("fuel_is_life/drill_down");

    private static final Identifier RETURN_TO_COLONY = directive("fuel_is_life/return_to_colony");
    static final Identifier SELL_ORE = directive("every_sale_counts/sell_ore");
    private static final Set<OreType> TOWER_ORES = Set.of(OreType.EINSTEINIUM, OreType.COBALTIUM, OreType.PLATINIUM);
    static final Identifier BUY_COMPONENT = directive("every_sale_counts/buy_component");
    static final Identifier INSTALL_SCANNER = directive("seeing_below/install_scanner");
    private static final Identifier FIND_ORE = directive("seeing_below/find_ore");
    static final Identifier REPAIR_HULL = directive("staying_safe/repair_hull");
    static final Identifier FIT_HOPPER = directive("staying_safe/fit_hopper");
    static final Identifier FUSE_BRICK = directive("staying_safe/fuse_brick");
    static final Identifier LINE_SLAB = directive("staying_safe/line_slab");
    private static final Identifier REACH_DEEP_CLAIM = directive("staying_safe/reach_deep_claim");
    static final Identifier BREACH_WORKINGS = directive("first_breach/breach_workings");
    static final Identifier FIND_PROSPECTOR = directive("company_property/find_prospector");
    static final Identifier TOW_PROSPECTOR = directive("company_property/tow_prospector");
    static final Identifier RESTORE_PROSPECTOR = directive("company_property/restore_prospector");
    private static final Identifier REACH_WORKINGS_FLOOR = directive("company_property/reach_workings_floor");
    /** What a player meets that binds a page: a hazard's hurt, static, hard rock, and so on (ADR 0208). */
    static final Identifier MET_HAZARD = directive("met/hazard");

    static final Identifier MET_STATIC = directive("met/static");
    static final Identifier MET_HEAT = directive("met/heat");
    static final Identifier MET_HARD_ROCK = directive("met/hard_rock");
    static final Identifier MET_OUTPOST = directive("met/outpost");
    static final Identifier MET_LISTENING = directive("met/listening");
    static final Identifier MET_LIGHT_TOWER = directive("met/light_tower");
    static final Identifier MET_RECOVERY = directive("met/recovery");
    static final Identifier MET_LIMPET = directive("met/limpet");
    static final Identifier MET_SCABS = directive("met/scabs");

    /** The steps done at a terminal in town, which the objective line names to nobody below (#2202). */
    static final Set<Identifier> DONE_IN_TOWN =
            Set.of(REFUEL_MOLE, REPAIR_HULL, FIT_HOPPER, FUSE_BRICK, RESTORE_PROSPECTOR);

    /** The steps nobody can do without a Prospector to find, tow, restore or fly (#2648). */
    static final Set<Identifier> NEEDS_A_PROSPECTOR =
            Set.of(FIND_PROSPECTOR, TOW_PROSPECTOR, RESTORE_PROSPECTOR, REACH_WORKINGS_FLOOR);

    private static final Set<HullCause> HAZARD_HURTS =
            Set.of(HullCause.LAVA, HullCause.HARD_LANDING, HullCause.GAS_BLAST, HullCause.HOT_ROCK);

    /** Layer 1, the Claim, and layer 2, the Old Workings. */
    private static final int THE_CLAIM = 1;

    private static final int THE_OLD_WORKINGS = 2;

    /**
     * The deepest layer a player can reach once they have done a step, for the steps that open one: a boarded Mole digs
     * the Claim, and the breach opens the Old Workings. The breach's trigger reads its layer here, and {@code
     * ObtainableItemsTest} asks each later step's items at it (#1856), so a new step that opens a layer goes here.
     */
    public static final Map<Identifier, Integer> OPENS_LAYER =
            Map.of(BOARD_MOLE, THE_CLAIM, BREACH_WORKINGS, THE_OLD_WORKINGS);

    private HandbookTriggers() {}

    /** Whether {@code id} is something a charter has met, which binds a page and is no step. */
    public static boolean isMet(Identifier id) {
        return id.getPath().startsWith("handbook/met/");
    }

    private static Identifier directive(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + path);
    }

    static void init() {
        TerminalEvents.POWERED.register((server, player) -> Directives.fire(player, POWER_TOWN));
        TerminalEvents.ACTED.register((server, type, player, action) -> onActed(type, player, action));
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, HandbookTriggers::onPodTick);
        UpgradeEvents.BOUGHT.register((server, player, pod, track, tier) -> onFitted(player, track));
        UpgradeEvents.FITTED.register((server, player, pod, track, tier) -> onFitted(player, track));
        BreachEvents.CROSSED.register(HandbookTriggers::onCrossed);
        HangarEvents.RESTORED.register((server, player, pod) -> {
            if (pod.chassis().equals(Chassis.PROSPECTOR)) {
                Directives.fire(player, RESTORE_PROSPECTOR);
            }
        });
        // The first relay is the first thing on the line: static is what comes of it.
        TransmissionEvents.DELIVERED.register((server, charter, player, transmission) -> {
            if (transmission.framing() == Transmission.Framing.RELAY) {
                HandbookProgress.meet(player, MET_STATIC);
            }
        });
        TerminalEvents.OPENED.register((server, type, player, pos) -> {
            if (type == HangarTerminal.TYPE) {
                HandbookProgress.meet(player, MET_RECOVERY);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % HandbookTuning.DEFAULT.triggerPollTicks() == 0) {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    creditPast(server, player);
                    pollPlayer(server, player);
                    pollMet(server, player);
                }
            }
        });
    }

    /** A part fitted from a unit or bought at the upgrade terminal: the scanner and the spoil hopper are steps. */
    private static void onFitted(ServerPlayer player, ComponentTrack track) {
        if (track == ComponentTrack.LISTENER) {
            HandbookProgress.meet(player, MET_LISTENING);
        }
        if (track == ComponentTrack.SCANNER) {
            Directives.fire(player, INSTALL_SCANNER);
        } else if (track == ComponentTrack.SPOIL_HOPPER) {
            Directives.fire(player, FIT_HOPPER);
        }
    }

    private static void onActed(TerminalType type, ServerPlayer player, Identifier action) {
        if (type == TerminalTypes.FUEL_PUMP && (action.equals(FuelPump.BUY) || action.equals(FuelPump.FILL))) {
            Directives.fire(player, REFUEL_MOLE);
        } else if (type == TerminalTypes.ORE_PROCESSOR
                && (action.equals(OreProcessor.SELL_CARGO) || action.equals(OreProcessor.SELL_INVENTORY))) {
            Directives.fire(player, SELL_ORE);
        } else if (type == TerminalTypes.ORE_PROCESSOR && action.equals(OreProcessor.FUSE_SPOIL)) {
            // The processor refuses a fuse that makes no brick, so an action that went through made one.
            Directives.fire(player, FUSE_BRICK);
        } else if (type == TerminalTypes.UPGRADE_TERMINAL && action.equals(UpgradeTerminal.BUY)) {
            Directives.fire(player, BUY_COMPONENT);
        } else if (type == TerminalTypes.REPAIR_STATION
                && (action.equals(RepairStation.REPAIR) || action.equals(RepairStation.REPAIR_TOTAL))) {
            Directives.fire(player, REPAIR_HULL);
        }
    }

    /** The first descent of a player from the Claim into the Old Workings. A vehicle's other riders are crossed on their own call. */
    private static void onCrossed(Entity entity, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        int breached = Objects.requireNonNull(OPENS_LAYER.get(BREACH_WORKINGS), "the breach opens a layer");
        if (entity instanceof ServerPlayer player && toLayer == breached && fromLayer == breached - 1) {
            Directives.fire(player, BREACH_WORKINGS);
        }
    }

    /**
     * Completes, for {@code player}'s charter, the power directive when the town had power before the charter could do
     * it. Public so that a test can credit one player, and not every player on the server, from a state it installs for
     * one tick. Does nothing for a state that is unreadable.
     */
    public static void creditPast(MinecraftServer server, ServerPlayer player) {
        TownPower power = TownPower.get(server);
        if (power.isReadable()
                && power.powered()
                && !HandbookProgress.completedFor(server, player.getUUID()).contains(POWER_TOWN)) {
            Directives.fire(player, POWER_TOWN);
        }
    }

    /**
     * Completes, for {@code player}'s charter, the directives that a place makes true: standing in the Deep Claim, coming within
     * {@link HandbookTuning#findProspectorBlocks()} blocks of a Prospector wreck, and being in a Prospector at the floor of the Old
     * Workings. Public so that a test can poll one player. Does nothing on the surface, and nothing while the saved progress is
     * unreadable; the reads for the other places wait until the player is in a layer.
     */
    public static void pollPlayer(MinecraftServer server, ServerPlayer player) {
        ServerLevel level = player.level();
        Optional<Zones.Zone> zone = Zones.of(level, player.getBlockY());
        if (zone.isEmpty()) {
            return;
        }
        Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
        ProspectorTrail.look(player, HandbookTuning.DEFAULT.findProspectorBlocks(), done.contains(TOW_PROSPECTOR));
        // The zone at the bottom of a layer: the Deep Claim in layer 1, Prospector's Run in layer 2.
        boolean onTheFloor = zone.get().index() == Zones.count(zone.get().layer()) - 1;
        fireOnce(player, done, REACH_DEEP_CLAIM, onTheFloor && zone.get().layer() == THE_CLAIM);
        fireOnce(
                player,
                done,
                REACH_WORKINGS_FLOOR,
                onTheFloor
                        && zone.get().layer() == THE_OLD_WORKINGS
                        && player.getVehicle() instanceof PodEntity pod
                        && pod.chassis().equals(Chassis.PROSPECTOR));
        if (!done.contains(FIND_PROSPECTOR) && prospectorWreckNear(level, player)) {
            Directives.fire(player, FIND_PROSPECTOR);
        }
    }

    /**
     * Binds the pages of what {@code player} meets now. Public so that a test can poll one player. Does nothing while
     * the saved state is unreadable.
     */
    public static void pollMet(MinecraftServer server, ServerPlayer player) {
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (charter.isEmpty() || HandbookProgress.readableData(server).isEmpty()) {
            return;
        }
        Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
        Optional<PodEntity> riding = player.getVehicle() instanceof PodEntity pod ? Optional.of(pod) : Optional.empty();
        Optional<Zones.Zone> zone = Zones.of(player.level(), player.getBlockY());
        meetOnce(
                player,
                done,
                MET_HAZARD,
                () -> riding.filter(pod -> HullLosses.sawAny(pod, HAZARD_HURTS)).isPresent());
        // Below the Claim's topsoil is where lava starts.
        meetOnce(
                player,
                done,
                MET_HEAT,
                () -> zone.filter(found -> found.layer() > THE_CLAIM || found.index() > 0)
                        .isPresent());
        meetOnce(
                player,
                done,
                MET_HARD_ROCK,
                () -> player.getInventory()
                        .contains(stack -> HandDrill.of(stack).isPresent()));
        meetOnce(player, done, MET_OUTPOST, () -> {
            if (player.getInventory().contains(stack -> stack.is(OutpostRegistry.KIT))) {
                return true;
            }
            return OutpostData.get(server).all().stream()
                    .anyMatch(outpost -> outpost.charter().equals(charter.get().id()));
        });
        meetOnce(player, done, MET_LIGHT_TOWER, () -> holdsTowerPart(player, riding));
        meetOnce(player, done, MET_RECOVERY, () -> inTrouble(server, player));
        meetOnce(player, done, MET_LIMPET, () -> ReadMarks.isRead(player, PodLimpets.FIRST_LIMPET_MARK));
        meetOnce(player, done, MET_SCABS, () -> ReadMarks.isRead(player, ScabWords.FIRST_MARK));
    }

    private static void meetOnce(ServerPlayer player, Set<Identifier> done, Identifier event, BooleanSupplier met) {
        if (!done.contains(event) && met.getAsBoolean()) {
            HandbookProgress.meet(player, event);
        }
    }

    private static boolean holdsTowerPart(ServerPlayer player, Optional<PodEntity> riding) {
        Predicate<ItemStack> part = stack -> stack.is(LightTowerRegistry.LIGHT_TOWER_ITEM)
                || OreRegistry.typeOf(stack).filter(TOWER_ORES::contains).isPresent();
        return player.getInventory().contains(part)
                || riding.filter(pod -> pod.cargo().entries().stream().anyMatch(entry -> part.test(entry.stack())))
                        .isPresent();
    }

    /** A cable in the pack, or the player's own Mole wrecked or run dry. */
    private static boolean inTrouble(MinecraftServer server, ServerPlayer player) {
        if (player.getInventory().contains(stack -> stack.is(PodRegistry.TOW_CABLE))) {
            return true;
        }
        Optional<HangarData.Slot> slot = HangarData.readable(server).flatMap(data -> data.slotOf(player.getUUID()));
        return slot.filter(HangarData.Slot::wrecked).isPresent()
                || Hangar.moleOf(server, player.getUUID())
                        .filter(PodEntity::stranded)
                        .isPresent();
    }

    private static boolean prospectorWreckNear(ServerLevel level, ServerPlayer player) {
        // entity-query: 10 blocks round the player, whose chunks are entity-ticking; a miss only delays a one-way
        // directive to the next poll
        return !level.getEntitiesOfClass(
                        PodEntity.class,
                        player.getBoundingBox().inflate(HandbookTuning.DEFAULT.findProspectorBlocks()),
                        pod -> pod.chassis().equals(Chassis.PROSPECTOR) && Wrecks.isWreck(pod))
                .isEmpty();
    }

    private static void onPodTick(PodEntity pod) {
        if (pod.tickCount % HandbookTuning.DEFAULT.triggerPollTicks() != 0) {
            return;
        }
        if (pod.chassis().equals(Chassis.PROSPECTOR) && PodTowing.isTowed(pod)) {
            towedProspector(pod);
        }
        // The scan reads thousands of blocks: it runs once for the pod, and only when a rider's charter still lacks
        // the directive.
        Supplier<Boolean> seesOre = Suppliers.memoize(() -> ScanSlice.hasOre(new LoadedBlocks(pod.level()), pod));
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                pilotedPod(pod, player, seesOre);
            }
        }
    }

    private static void pilotedPod(PodEntity pod, ServerPlayer player, Supplier<Boolean> seesOre) {
        MinecraftServer server = player.level().getServer();
        Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
        if (!done.contains(FIND_ORE) && seesOre.get()) {
            Directives.fire(player, FIND_ORE);
        }
        // A pod that has the hopper, however it came by it: a pilot who fitted one before the step existed has done it.
        fireOnce(player, done, FIT_HOPPER, PodLining.hasHopper(pod));
        // A lining that has laid a brick, by hand or by the liner, running or ended.
        fireOnce(player, done, LINE_SLAB, PodLining.of(pod).used() > 0);
        if (pod.chassis().equals(Chassis.MOLE)) {
            pilotedMole(pod, player, done);
        }
    }

    /** A Prospector on a cable inside the colony: the players riding the pod that tows it have towed it home. */
    private static void towedProspector(PodEntity towed) {
        MinecraftServer server = Objects.requireNonNull(
                towed.level().getServer(), () -> "a pod ticking on the server has no server on its level");
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        Optional<PodEntity> tower = PodTowing.tower(towed);
        if (colony.isEmpty() || tower.isEmpty() || !inColony(towed, colony.get())) {
            return;
        }
        for (Entity passenger : tower.get().getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                fireOnce(player, HandbookProgress.completedFor(server, player.getUUID()), TOW_PROSPECTOR, true);
            }
        }
    }

    private static void pilotedMole(PodEntity pod, ServerPlayer player, Set<Identifier> done) {
        MinecraftServer server = player.level().getServer();
        fireOnce(player, done, BOARD_MOLE, true);
        fireOnce(player, done, FLY_MOLE, pod.flying());
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        if (colony.isEmpty()) {
            return;
        }
        // Ore in the bay, not a depth: the surface rock holds none, so this is the dive that reached some.
        fireOnce(
                player,
                done,
                DRILL_DOWN,
                // Ore dug below the town: the Haul Road's shallow vein (#2201) is not yet the way down.
                player == pod.getControllingPassenger()
                        && !pod.cargo().entries().isEmpty()
                        && below(pod, colony.get()));
        fireOnce(player, done, RETURN_TO_COLONY, done.contains(DRILL_DOWN) && inColony(pod, colony.get()));
    }

    /** In a layer, or well under the colony's ground. */
    private static boolean below(PodEntity pod, ColonySite.Placed colony) {
        return LayerChain.layerAt(pod.level(), pod.getBlockY()).isPresent()
                || pod.getBlockY() < colony.groundY() - ObjectiveLine.BELOW;
    }

    private static void fireOnce(ServerPlayer player, Set<Identifier> done, Identifier directive, boolean happened) {
        if (happened && !done.contains(directive)) {
            Directives.fire(player, directive);
        }
    }

    /** On the colony's pad: inside its square, from just under the ground to the height it is cleared to. */
    public static boolean inColony(PodEntity pod, ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        return pod.level().dimension() == Level.OVERWORLD
                && Math.abs(pod.getX() - colony.center().getX()) <= half
                && Math.abs(pod.getZ() - colony.center().getZ()) <= half
                && pod.getY() >= colony.groundY() - 1
                && pod.getY() <= colony.groundY() + ColonyTuning.DEFAULT.clearHeight();
    }
}
