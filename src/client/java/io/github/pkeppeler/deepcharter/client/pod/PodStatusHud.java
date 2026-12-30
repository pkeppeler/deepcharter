package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.layer.BreachHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.SuitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.scab.ScabLid;
import io.github.pkeppeler.deepcharter.creature.scab.ScabWords;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.fuel.CarriedFuel;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.layer.Altimeter;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodBrace;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodLooseOre;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.pod.PodSprint;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Plain text readout of the ridden pod; its margin, spacing and colour are the HUD theme's. One line to a row, until it
 * would lie over the lines chat shows (#2588): both hang from the left edge, so chat cannot be narrowed clear of it, as
 * it is of the cockpit's plate, and the readout gives way instead, by the plate's rule ({@link CockpitHud#fitting}).
 */
public final class PodStatusHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_status");

    private PodStatusHud() {}

    public static void init() {
        HudElementRegistry.addLast(ID, PodStatusHud::extract);
        HudKeepClear.register(PodStatusHud::keepClear);
    }

    /**
     * The pod's own lines: the four values, the fuel's saying what the engine burns ({@link Kind#BASE}), then the
     * hopper's spoil, and whether the pod is stranded (#963). The hull is shown as points out of the most the pod's
     * parts allow: the client works the maximum out itself, from the synced component state ({@link
     * io.github.pkeppeler.deepcharter.pod.PodComponents#STATE}).
     */
    private static List<Line> statusLines(PodEntity pod) {
        HudLook look = HudLook.current();
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(
                Component.translatable("hud.deepcharter.pod.hull", Math.round(pod.hull()), Math.round(pod.maxHull())),
                look.podStatusColor()));
        lines.add(new Line(fuelLine(pod), look.podStatusColor()));
        lines.add(
                new Line(Component.translatable("hud.deepcharter.pod.cargo", pod.cargoUsed()), look.podStatusColor()));
        lines.add(new Line(
                Component.translatable(
                        "hud.deepcharter.pod.depth", Altimeter.readingNumber(pod.level(), pod.getBlockY())),
                look.podStatusColor()));
        float soot = EngineSoot.soot(pod);
        long slower = Math.round((1 - EngineSoot.output(soot)) * 100);
        if (EngineSoot.isLimp(soot)) {
            lines.add(new Line(Component.translatable("hud.deepcharter.pod.soot_limp"), look.podStatusColor()));
        } else if (slower >= 1) {
            // Only once it costs something: no line for a clean engine or the grace, and never a "0%".
            lines.add(new Line(
                    Component.translatable(
                            "hud.deepcharter.pod.soot",
                            Math.round(soot),
                            slower,
                            Math.round((EngineSoot.burn(soot) - 1) * 100)),
                    look.podStatusColor()));
        }
        // The rack's brick is the slot by the hotbar (SlagSlotHud); the plate carries the hopper.
        if (PodLining.hasHopper(pod)) {
            lines.add(new Line(
                    Component.translatable(
                            "hud.deepcharter.pod.spoil",
                            PodLining.of(pod).spoil(),
                            PodLiningTuning.DEFAULT.spoilCapacity()),
                    look.podStatusColor()));
        }
        if (pod.stranded()) {
            lines.add(new Line(Component.translatable("hud.deepcharter.pod.stranded"), look.podStatusColor()));
        }
        return lines;
    }

    /** The line shown, in its own colour, while the pod runs on its sprint boost (#1276): what it adds. */
    public static Optional<Component> sprintLine(PodEntity pod) {
        return PodSprint.boosting(pod)
                ? Optional.of(Component.translatable("hud.deepcharter.pod.sprint", PodSprint.boostPercent()))
                : Optional.empty();
    }

    /**
     * The fuel line, which also says what the engine burns now (#1438), in the FUEL tab's short names: the solid fuel
     * still in the tank and its litres rounded up, so the last of it never reads 0, as it burns first; else pump fuel;
     * and only the percentage for an empty tank, where nothing burns. One line, not two: the readout has no line to
     * spare on the smallest GUIs.
     */
    public static Component fuelLine(PodEntity pod) {
        int percent = Math.round(pod.fuel());
        if (!(pod.fuel() > 0f)) {
            return Component.translatable("hud.deepcharter.pod.fuel", percent);
        }
        return EngineSoot.solidLeft(pod)
                .<Component>map(solid -> Component.translatable(
                        "hud.deepcharter.pod.burns_solid", percent, solid.shortName(), (int) Math.ceil(solid.litres())))
                .orElseGet(() -> Component.translatable("hud.deepcharter.pod.burns_pump", percent));
    }

    /** The warning line shown, in its own colour, while lava burns the hull. A heat shield with bricks left soaks the lava: the hull is not burning then, and {@link #glazeLine} says so. */
    public static Optional<Component> burningLine(PodEntity pod) {
        boolean soaked = PodHeatShield.tier(pod) > 0 && pod.glazeBricks() > 0;
        return pod.hullBurning() && !soaked
                ? Optional.of(Component.translatable("hud.deepcharter.pod.burning"))
                : Optional.empty();
    }

    /**
     * The warning line shown, in the burning colour, while the tank is low or the pod is stranded. To a {@code player}
     * who carries pod fuel (#2254) it names the key that opens the pod screen, and the slot; to one with fuel in a can
     * (#2275), getting out to pour it; and in a stranded pod with neither, what a crewmate can bring.
     */
    public static Optional<Component> refuelLine(LocalPlayer player, PodEntity pod) {
        if (!PodFuel.isLow(pod.fuel()) && !pod.stranded()) {
            return Optional.empty();
        }
        boolean dry = pod.stranded();
        return switch (CarriedFuel.of(player)) {
            case SOLID ->
                Optional.of(Component.translatable(
                        dry ? "hud.deepcharter.pod.no_fuel_carried" : "hud.deepcharter.pod.low_fuel_carried",
                        Component.keybind("key.inventory")));
            case CAN ->
                Optional.of(Component.translatable(
                        dry ? "hud.deepcharter.pod.no_fuel_can" : "hud.deepcharter.pod.low_fuel_can",
                        Component.keybind("key.sneak")));
            case NONE ->
                dry ? Optional.of(Component.translatable("hud.deepcharter.pod.no_fuel_bring")) : Optional.empty();
        };
    }

    /** The warning line shown, in the burning colour, while lava touches a pod with a heat shield (#482): the bricks it has left to burn, or that they are spent. */
    public static Optional<Component> glazeLine(PodEntity pod) {
        if (!pod.hullBurning() || PodHeatShield.tier(pod) == 0) {
            return Optional.empty();
        }
        return Optional.of(
                pod.glazeBricks() > 0
                        ? Component.translatable("hud.deepcharter.pod.glaze_holding", pod.glazeBricks())
                        : Component.translatable("hud.deepcharter.pod.glaze_spent"));
    }

    /**
     * The coolant line (#1666) of a pod with a coolant system: the canisters left in its rack over what it holds, a
     * part-used one as its share to a tenth, always shown. Under one canister left it is the low line, an alert, so a
     * pilot sees the rack run down before lava touches. Nothing for an unreadable rack, which the pump cannot fill
     * either: the pod simply has no coolant then. Nor while lava burns the hull over an empty rack: {@link
     * #coolantBurnLine} says then what to do, and the rack is said once (#2770).
     */
    public static Optional<Component> coolantLine(PodEntity pod) {
        if (PodCoolant.tier(pod) == 0
                || !PodCoolant.isReadable(pod)
                || (pod.hullBurning() && PodCoolant.quenches(pod) == 0)) {
            return Optional.empty();
        }
        String left = String.format(Locale.ROOT, "%.1f", PodCoolant.canisters(pod));
        int holds = PodCoolant.capacity(pod) / PodCoolantTuning.DEFAULT.quenchesPerCanister();
        boolean low = PodCoolant.quenches(pod) < PodCoolantTuning.DEFAULT.quenchesPerCanister();
        String key = low ? "hud.deepcharter.pod.coolant_low" : "hud.deepcharter.pod.coolant";
        return Optional.of(Component.translatable(holds == 1 ? key + "_one" : key, left, holds));
    }

    /**
     * The warning line shown, in the burning colour, while lava touches a pod with a coolant system: PRIMING while the
     * rack holds coolant and the nozzles wait out the tier's prime (the hull burns meanwhile, and this says why), DRY
     * when the rack is empty. Nothing for an unreadable rack.
     */
    public static Optional<Component> coolantBurnLine(PodEntity pod) {
        if (!pod.hullBurning() || PodCoolant.tier(pod) == 0 || !PodCoolant.isReadable(pod)) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(
                PodCoolant.quenches(pod) > 0
                        ? "hud.deepcharter.pod.coolant_priming"
                        : "hud.deepcharter.pod.coolant_dry"));
    }

    /**
     * The warning line shown, steady, while the load is at or over the climb limit ({@link PodLoad#cannotClimb},
     * #1449): the held rotor cannot climb, though the pod still drives. At or over the brake limit it also says a fall
     * lands hard, rotor held or not (#1971). It labels the cockpit's overloaded lamp, and is the plain HUD's only
     * overload cue.
     */
    public static Optional<Component> overloadedLine(PodEntity pod) {
        PodLoad load = PodLoad.of(pod);
        if (!load.cannotClimb()) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(
                load.cannotBrake() ? "hud.deepcharter.pod.overloaded_falls" : "hud.deepcharter.pod.overloaded"));
    }

    /**
     * The warning line shown, steady, while any rider carries ore loose in their pack ({@link PodLooseOre}, ADR 0110):
     * the ore weighs double, cramps the cab and rattles on a hard landing. It names the cause of the slowdown.
     */
    public static Optional<Component> looseLine(PodEntity pod) {
        return PodLooseOre.of(pod).any()
                ? Optional.of(Component.translatable("hud.deepcharter.pod.loose"))
                : Optional.empty();
    }

    /** The warning line while a rider's head is under water and the cab leaks (#2163): the cause and its fix. */
    public static Optional<Component> leakLine(PodEntity pod) {
        if (!PodSeals.riderUnderWater(pod)) {
            return Optional.empty();
        }
        return switch (PodSeals.leak(pod)) {
            case SEALED -> Optional.empty();
            // What to do is on the limpets' own lines.
            case LIMPETS -> Optional.of(Component.translatable("hud.deepcharter.pod.leak_limpets"));
            case DEPTH -> Optional.of(depthLeakLine(pod, PodSeals.pressureAt(pod)));
            case HULL ->
                Optional.of(Component.translatable(
                        "hud.deepcharter.pod.leak_hull", Math.round(PodWaterTuning.DEFAULT.leakHullShare() * 100)));
        };
    }

    /**
     * The two lines shown while limpets are on the hull (#921): how many, and what the worst of them has come to; then
     * the way off that is nearest to hand now. Nothing on a clean hull.
     */
    public static List<Component> limpetLines(PodEntity pod) {
        PodLimpets.State state = PodLimpets.of(pod);
        int on = state.grips().size();
        if (on == 0) {
            return List.of();
        }
        if (UndertowSigns.isNear(pod)) {
            // They count nothing while it is awake (#922), so there is no count and no cure to show.
            return List.of(Component.translatable("hud.deepcharter.pod.limpets_still", on));
        }
        OptionalInt crack = state.nextCrack();
        int eaten = PodLimpetTuning.DEFAULT.pressSeconds() - state.leaked();
        boolean leaks = PodLimpets.leaks(pod);
        Component what;
        if (leaks && state.presses()) {
            what = Component.translatable("hud.deepcharter.pod.limpets_press", on);
        } else if (leaks && (crack.isEmpty() || eaten <= crack.getAsInt())) {
            what = Component.translatable("hud.deepcharter.pod.limpets_eaten", on, eaten);
        } else if (crack.isPresent()) {
            what = Component.translatable(
                    state.cracked() == 0 ? "hud.deepcharter.pod.limpets_crack" : "hud.deepcharter.pod.limpets_next",
                    on,
                    crack.getAsInt());
        } else {
            what = Component.translatable("hud.deepcharter.pod.limpets_hold", on);
        }
        return List.of(what, limpetFix(pod, state));
    }

    private static Component limpetFix(PodEntity pod, PodLimpets.State state) {
        int hot = PodLimpets.heatSeconds(pod);
        if (!pod.isInWater()) {
            return Component.translatable(
                    "hud.deepcharter.pod.limpets_dry", Math.max(1, PodLimpetTuning.DEFAULT.drySeconds() - state.dry()));
        }
        if (PodSprint.hot(pod) && hot > 0) {
            return Component.translatable("hud.deepcharter.pod.limpets_heating", state.heat(), hot);
        }
        if (pod.getPassengers().stream().anyMatch(rider -> PodSeat.isOperator(pod, rider))) {
            return Component.translatable("hud.deepcharter.pod.limpets_fix_arm");
        }
        // A pod with no power neither sprints nor climbs: a hand is all that is left.
        boolean powered = PodEvents.isPowered(pod);
        if (powered && hot > 0) {
            return Component.translatable(
                    "hud.deepcharter.pod.limpets_fix_hot",
                    hot,
                    Component.keybind("key.sprint"),
                    Component.keybind("key.forward"));
        }
        OptionalInt air = powered ? PodLimpets.airAbove(pod) : OptionalInt.empty();
        if (air.isPresent()) {
            return Component.translatable("hud.deepcharter.pod.limpets_fix_dry", air.getAsInt());
        }
        if (PodLimpets.inReach(pod)) {
            return Component.translatable("hud.deepcharter.pod.limpets_fix_hand", Component.keybind("key.attack"));
        }
        // It cannot back out dry either: the pod's fuel lines say how to feed it.
        return Component.translatable(
                powered ? "hud.deepcharter.pod.limpets_fix_room" : "hud.deepcharter.pod.limpets_fix_refuel");
    }

    /** Ticks between two looks for crust: the readout is asked for several times a frame. */
    private static final int LID_LOOK_TICKS = 5;

    private record LidLook(int pod, int look, Optional<ScabLid> lid) {}

    private static @Nullable LidLook lastLid;

    /**
     * The lines shown while the Scabs' crust shuts the bore (#931): how far off, how many rows, and whether it is still
     * hot; and for a person's first lids what gets the pod through it.
     */
    public static List<Component> lidLines(LocalPlayer player, PodEntity pod) {
        int look = player.tickCount / LID_LOOK_TICKS;
        LidLook last = lastLid;
        if (last == null || last.pod() != pod.getId() || last.look() != look) {
            last = new LidLook(pod.getId(), look, ScabLid.over(pod));
            lastLid = last;
        }
        return last.lid()
                .map(lid -> {
                    List<Component> lines = new ArrayList<>(List.of(lidLine(pod, lid)));
                    if (pod.getControllingPassenger() == player) {
                        lidFix(pod, lid, ScabWords.isLearning(player)).ifPresent(lines::add);
                    }
                    return List.copyOf(lines);
                })
                .orElse(List.of());
    }

    /** Where {@code lid} is from the pod as it faces, how many rows, and how many of them are hot. */
    public static Component lidLine(PodEntity pod, ScabLid lid) {
        if (lid.way() == Direction.UP && lid.blocks() == 0) {
            return Component.translatable("hud.deepcharter.pod.scab_overhead", lid.rows(), lid.hot());
        }
        return lid.way() == Direction.UP
                ? Component.translatable("hud.deepcharter.pod.scab_shut", lid.blocks(), lid.rows(), lid.hot())
                : Component.translatable(
                        "hud.deepcharter.pod.scab_aside",
                        Component.translatable("hud.deepcharter.scab_side."
                                + sideOf(pod, lid.way()).name().toLowerCase(Locale.ROOT)),
                        lid.blocks(),
                        lid.rows(),
                        lid.hot());
    }

    private enum Side {
        AHEAD,
        BEHIND,
        LEFT,
        RIGHT
    }

    private static Side sideOf(PodEntity pod, Direction way) {
        Direction facing = Direction.fromYRot(pod.getYRot());
        if (way == facing) {
            return Side.AHEAD;
        }
        if (way == facing.getOpposite()) {
            return Side.BEHIND;
        }
        return way == facing.getClockWise() ? Side.RIGHT : Side.LEFT;
    }

    /**
     * What the one at the controls can do about {@code lid} now: how far the push is, or what stops it; and to one who
     * is still {@code learning}, what to press.
     */
    public static Optional<Component> lidFix(PodEntity pod, ScabLid lid, boolean learning) {
        String line = "hud.deepcharter.pod.scab_";
        if (!(pod.fuel() > 0f)) {
            return Optional.of(Component.translatable(line + "no_fuel"));
        }
        if (pod.pushing() > 0) {
            return Optional.of(Component.translatable(line + "pushing", pod.pushing()));
        }
        if (lid.way() == Direction.UP && PodLoad.of(pod).cannotClimb()) {
            return Optional.of(Component.translatable(line + "too_heavy"));
        }
        if (!learning) {
            return Optional.empty();
        }
        if (lid.way() == Direction.UP) {
            return Optional.of(Component.translatable(line + "push", Component.keybind("key.jump")));
        }
        return Optional.of(
                switch (sideOf(pod, lid.way())) {
                    case AHEAD ->
                        // The rescue tug has no drill, and drives through.
                        Component.translatable(
                                line + (pod.chassis().isTug() ? "push" : "drill"), Component.keybind("key.forward"));
                    case BEHIND -> Component.translatable(line + "push_back", Component.keybind("key.back"));
                    case LEFT -> Component.translatable(line + "turn", Component.keybind("key.left"));
                    case RIGHT -> Component.translatable(line + "turn", Component.keybind("key.right"));
                });
    }

    /** The depth leak's line: the lowest hull tier the chassis fits that seals {@code pressure}, or too deep. */
    public static Component depthLeakLine(PodEntity pod, int pressure) {
        OptionalInt tier = PodSeals.fittableTierSealing(pod, pressure);
        return tier.isPresent()
                ? Component.translatable("hud.deepcharter.pod.leak_depth", tier.getAsInt())
                : Component.translatable("hud.deepcharter.pod.leak_too_deep");
    }

    /** The air clock under a leak (#2163): the cockpit hides vanilla's bubbles, so seconds left, then DROWNING. */
    public static Optional<Component> airLine(LocalPlayer player, PodEntity pod) {
        if (PodSeals.leak(pod) == PodSeals.Leak.SEALED || !player.isUnderWater()) {
            return Optional.empty();
        }
        return Optional.of(
                player.getAirSupply() <= 0
                        ? Component.translatable("hud.deepcharter.pod.drowning")
                        : Component.translatable("hud.deepcharter.pod.air_left", PodSeals.airSecondsLeft(player)));
    }

    /** Amber, red at and under {@link PodWaterTuning#urgentAirSeconds}, and blinking red for DROWNING. */
    private static int airColor(LocalPlayer player, HudLook look) {
        if (player.getAirSupply() <= 0) {
            return (player.tickCount / SuitLook.current().blinkTicks()) % 2 == 0
                    ? look.podBurningColor()
                    : look.podStatusColor();
        }
        return PodSeals.airUrgent(player) ? look.podBurningColor() : look.podHardLandingColor();
    }

    /** The line shown while the pod is in water (#2163): water drags the drive, so the pilot sees why it is slow. */
    public static Optional<Component> waterLine(PodEntity pod) {
        return pod.isInWater()
                ? Optional.of(Component.translatable(
                        "hud.deepcharter.pod.water_drag", Math.round(PodWaterTuning.DEFAULT.driveShare() * 100)))
                : Optional.empty();
    }

    /** What the Undertow (#922) does to the pod now, and what the one at the controls can do about it. */
    public static Optional<Component> undertowLine(PodEntity pod) {
        UndertowSigns.Signs signs = UndertowSigns.of(pod);
        String line = "hud.deepcharter.pod.undertow_";
        return switch (signs.does()) {
            case NOTHING -> Optional.empty();
            case STIRS -> Optional.of(Component.translatable(line + "stirs", signs.seconds()));
            case DRIFTS -> Optional.of(Component.translatable(line + "drifts", signs.seconds()));
            case PULLS ->
                Optional.of(Component.translatable(
                        line + "pulls", Component.keybind("key.sprint"), Component.keybind("key.forward")));
            case SHELTERED -> Optional.of(Component.translatable(line + "sheltered"));
            case COILS -> {
                Component drill = Component.keybind("key.sprint");
                if (!PodEvents.isPowered(pod)) {
                    yield Optional.of(Component.translatable(line + "dry"));
                }
                yield Optional.of(
                        signs.seconds() > 0
                                ? Component.translatable(line + "coils", signs.seconds(), drill)
                                : Component.translatable(line + "crushes", signs.coils(), drill));
            }
            case GATHERS -> Optional.of(Component.translatable(line + "gathers", signs.seconds()));
            case THROWS -> Optional.of(Component.translatable(line + "throws"));
        };
    }

    /** The warning line shown while the alarm of the pod's zone rings (#973, {@link DrifterAlarm}): the seconds it has left. */
    public static Optional<Component> drifterAlarmLine(PodEntity pod) {
        return DrifterAlarm.warning(pod)
                .map(state -> Component.translatable(
                        DrifterAlarm.inLattice(pod.level(), pod.getBlockY())
                                ? "hud.deepcharter.pod.lattice_alarm"
                                : DrifterAlarm.isOfScabs(pod.level(), pod.getBlockY())
                                        ? "hud.deepcharter.pod.lava_alarm"
                                        : "hud.deepcharter.pod.drifter_alarm",
                        state.seconds()));
    }

    /**
     * The lines shown, in their own colour, about the breach crust (#378), from one look at the crust ahead: when the hull would not outlast it, the slabs to it (or that
     * the pod is in it), the hull, what the crust rows left would take and, over open space, what the drop under the
     * crust would (#1387); then what a breach brace does about that, if the pod has one. {@code resting} is whether
     * the pod is on the ground with its pilot giving no input.
     */
    public static CrustLines crustLines(PodEntity pod, boolean resting) {
        PodBrace.Status status = PodBrace.status(pod, resting);
        List<Component> lines = new ArrayList<>();
        status.warning().ifPresent(warning -> lines.add(crustLine(warning)));
        switch (status.patching()) {
            case IDLE -> {}
            case WAITS_FOR_REST -> lines.add(Component.translatable("hud.deepcharter.pod.brace_waits"));
            case NO_ORE -> lines.add(Component.translatable("hud.deepcharter.pod.brace_dry"));
            case NO_CHEAP_ORE -> lines.add(Component.translatable("hud.deepcharter.pod.brace_dear"));
            case WORKING -> lines.add(Component.translatable("hud.deepcharter.pod.brace_working"));
        }
        return new CrustLines(
                lines, status.warning().filter(PodStatusHud::pricesDrop).isPresent());
    }

    /**
     * The crust's lines, and whether the warning among them prices the drop under the crust (#1387), which the {@code
     * VOID BELOW} line then leaves to it.
     */
    public record CrustLines(List<Component> lines, boolean pricesDrop) {
        public CrustLines {
            lines = List.copyOf(lines);
        }
    }

    /** Whether the crust warning carries the drop's price: a drop that costs a hull point or more. */
    private static boolean pricesDrop(PodBrace.Warning warning) {
        return Math.round(warning.drop()) > 0;
    }

    /**
     * The crust warning's line: the slabs down (or that the pod is in the crust), the hull and the crust's price, and
     * the drop's when it costs a hull point or more.
     */
    private static Component crustLine(PodBrace.Warning warning) {
        boolean priced = pricesDrop(warning);
        String key = (warning.slabsAway() > 0 ? "hud.deepcharter.pod.crust_ahead" : "hud.deepcharter.pod.crust_in")
                + (priced ? "_drop" : "");
        List<Object> args = new ArrayList<>();
        if (warning.slabsAway() > 0) {
            args.add(warning.slabsAway());
        }
        args.add(Math.round(warning.hull()));
        args.add(Math.round(warning.cost()));
        if (priced) {
            long drop = Math.round(warning.drop());
            args.add(drop);
        }
        return Component.translatable(key, args.toArray());
    }

    /**
     * The warning line shown, in the hard-landing colour, while the pod stands over a cavity its scanner senses
     * ({@link VoidBelow#sensed}, #1392): the blocks it would fall, the hull the landing takes and what to do, brake
     * with the rotor; a pod too heavy to brake gets the line without the action, beside the overload line that says
     * so. Where the drill breaks through is on the scanner, which draws the fall: the line stays short enough to keep
     * clear of the scanner's panel on the narrowest GUI. Nothing in the air, where the hard-landing line speaks
     * instead, and nothing beside a crust warning that already prices the drop: one cause, one line.
     */
    public static Optional<Component> voidBelowLine(PodEntity pod, CrustLines crust) {
        if (!pod.onGround() || crust.pricesDrop()) {
            return Optional.empty();
        }
        String key = PodLoad.of(pod).cannotBrake()
                ? "hud.deepcharter.pod.void_below_heavy"
                : "hud.deepcharter.pod.void_below";
        return VoidBelow.sensed(pod)
                .map(cavity -> Component.translatable(key, cavity.fall(), Math.round(cavity.cost())));
    }

    /** Whether the ridden pod is at rest as the local pilot sees it: on the ground, with no drill, drive or rotor key held. */
    private static boolean resting(LocalPlayer player, PodEntity pod) {
        return pod.onGround() && PodBrace.idle(player.input.keyPresses);
    }

    /**
     * The line shown, in its own colour, while the pilot lines the slab: the part being laid (lid, lava or ring) and
     * the bricks placed so far.
     */
    public static Optional<Component> liningLine(PodEntity pod) {
        PodLining.State lining = PodLining.of(pod);
        if (!lining.working()) {
            return Optional.empty();
        }
        return Optional.of(
                switch (lining.part()) {
                    case CRACK -> Component.translatable("hud.deepcharter.pod.lining_crack", lining.used());
                    case LID -> Component.translatable("hud.deepcharter.pod.lining_lid", lining.used());
                    case LAVA -> Component.translatable("hud.deepcharter.pod.lining_lava", lining.used());
                    case RING -> Component.translatable("hud.deepcharter.pod.lining_ring", lining.used());
                    case MOUTH ->
                        Component.translatable(
                                "hud.deepcharter.pod.lining_mouth",
                                lining.used(),
                                lining.used() + PodLining.mouth(pod).cells().size());
                });
    }

    /**
     * The line shown, in the lining's colour, while the fitter is on lava watch (#713), and the bricks laid on it while
     * they cover lava: the pod is not held, so nothing else tells the pilot whether the lava beside them is seen to.
     */
    public static Optional<Component> fitterLine(PodEntity pod) {
        PodFitter.State watch = PodFitter.of(pod);
        if (watch.by().isEmpty()) {
            return Optional.empty();
        }
        // Ahead of the rest: the watch lays no lid, so this lava is the pilot's to climb out of.
        if (watch.above()) {
            return Optional.of(Component.translatable("hud.deepcharter.pod.lava_above"));
        }
        return Optional.of(
                watch.shown()
                        ? Component.translatable("hud.deepcharter.pod.fitter_covers", watch.used())
                        : Component.translatable("hud.deepcharter.pod.fitter_watches"));
    }

    /**
     * The warning line shown, in the burning colour, while a brick of the lining cracks beside a running pod (#715).
     * The hairline is only seen and heard. A pod without power neither strains a wall nor lays a brick.
     */
    public static Optional<Component> crackLine(LocalPlayer player, PodEntity pod) {
        return LiningStrain.sign(pod)
                .filter(sign -> PodEvents.isPowered(pod))
                .flatMap(sign -> crackLine(sign, crackReader(sign, player, pod)));
    }

    /** Who reads that a brick cracks, by what they can do about it. */
    public enum CrackReader {
        PILOT,
        /** The fitter, with a brick to lay and no watch on (#713). */
        FITTER,
        /** Anybody in a pod whose fitter is on lava watch: it lays the brick, and the pilot's key is refused. */
        UNDER_WATCH,
        RIDER,
        /** A rider of a pod with nobody at its controls. */
        WITHOUT_PILOT
    }

    private static CrackReader crackReader(LiningStrain.Sign sign, LocalPlayer player, PodEntity pod) {
        if (PodFitter.of(pod).by().isPresent()) {
            return CrackReader.UNDER_WATCH;
        }
        if (sign.fitter() && PodSeat.isFitter(pod, player)) {
            return CrackReader.FITTER;
        }
        if (pod.getControllingPassenger() == null) {
            return CrackReader.WITHOUT_PILOT;
        }
        return pod.getControllingPassenger() == player ? CrackReader.PILOT : CrackReader.RIDER;
    }

    /**
     * That the brick cracks, or already spits, and what the {@code reader} can do. The pilot's press lays it again, or
     * with no brick to lay, the fitter's, or they leave. Another rider tells who can lay it, or with nobody at the
     * controls and no brick with a fitter, lays it on foot.
     */
    public static Optional<Component> crackLine(LiningStrain.Sign sign, CrackReader reader) {
        Optional<String> line = switch (sign.phase()) {
            case HAIRLINE -> Optional.empty();
            case WARNING -> Optional.of("hud.deepcharter.pod.lining_cracks");
            case WEEPING -> Optional.of("hud.deepcharter.pod.lining_weeps");
        };
        return line.map(key -> switch (reader) {
            case PILOT ->
                sign.stocked()
                        ? Component.translatable(key, Component.keybind("key.deepcharter.line_slab"))
                        : Component.translatable(key + (sign.fitter() ? "_ask" : "_dry"));
            case FITTER -> Component.translatable(key, Component.keybind("key.deepcharter.line_slab"));
            case UNDER_WATCH -> Component.translatable(key + "_watch");
            case RIDER -> Component.translatable(key + (!sign.stocked() && sign.fitter() ? "_ask" : "_seen"));
            case WITHOUT_PILOT -> Component.translatable(key + (sign.fitter() ? "_ask" : "_alone"));
        });
    }

    /** The line shown, in the lining's colour, while somebody aboard works the brick press (#2508): how far it is. */
    public static Optional<Component> pressLine(PodEntity pod) {
        PodPress.State press = PodPress.of(pod);
        return press.working()
                ? Optional.of(Component.translatable("hud.deepcharter.pod.pressing", press.made(), press.batch()))
                : Optional.empty();
    }

    /** The line shown, in its own colour, for a pod with a liner: the slabs it can sink before the next ring. The rack count is in the stock line. */
    public static Optional<Component> linerLine(PodEntity pod) {
        return PodLiner.slabsToNextRing(pod).map(slabs -> Component.translatable("hud.deepcharter.pod.liner", slabs));
    }

    /**
     * The lines shown, in their own colour, for a pod whose sounder hears a pocket: the slabs down to the nearest pocket of the footprint (or that the
     * drill is bleeding it), and the sides a sidestep would meet one on.
     */
    public static List<Component> sounderLines(PodEntity pod) {
        PodSounder.State state = PodSounder.reading(pod).orElse(PodSounder.State.EMPTY);
        List<Component> lines = new ArrayList<>();
        // The drill waits on a pocket in the slab it bores next: the one below, or the one beside in the direction
        // it bores.
        Direction bore = pod.drillDirection();
        boolean bleeding = pod.drilling()
                && PodSounder.bleedPauseTicks(pod) > 0
                && (bore == Direction.DOWN ? state.down() == 1 : state.marks(bore));
        if (bleeding) {
            lines.add(Component.translatable("hud.deepcharter.pod.seepage_bleeding"));
        } else if (state.down() > 0) {
            lines.add(Component.translatable("hud.deepcharter.pod.seepage", state.down()));
        }
        if (state.beside() != 0) {
            MutableComponent sides = Component.empty();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (state.marks(side)) {
                    sides.append(sides.getSiblings().isEmpty() ? CommonComponents.EMPTY : CommonComponents.SPACE);
                    sides.append(Component.translatable("hud.deepcharter.pod.seepage_side." + side.getName()));
                }
            }
            lines.add(Component.translatable("hud.deepcharter.pod.seepage_beside", sides));
        }
        return lines;
    }

    /** The warning line shown, in its own colour, after a lining stopped for want of slag brick. */
    public static Optional<Component> outOfBrickLine(PodEntity pod) {
        return PodLining.of(pod).dry()
                ? Optional.of(Component.translatable("hud.deepcharter.pod.lining_dry"))
                : Optional.empty();
    }

    /** The warning line shown, in its own colour, while the pod sinks faster than it can land without damage. */
    public static Optional<Component> hardLandingLine(PodEntity pod) {
        // The pod is moved by the server: the client reads its speed from where it was last tick.
        double sinkSpeed = HardLanding.sinkSpeed(pod.getY() - pod.yo);
        return HardLanding.isHard(PodStats.of(pod), sinkSpeed)
                ? Optional.of(Component.translatable("hud.deepcharter.pod.hard_landing"))
                : Optional.empty();
    }

    /**
     * What a line of the readout is: one of the pod's standing values (the four, and what the engine burns, which the
     * cockpit's plate draws itself and never drops), a note, or a warning (a cockpit lights a lamp for a warning).
     */
    public enum Kind {
        BASE,
        INFO,
        ALERT
    }

    /**
     * The warnings, the most urgent first: where the readout has no room for them all, on the cockpit's plate or plain
     * beside chat, the last ones here give way ({@link CockpitHud#fitting}). What is taking the hull comes first, the
     * Undertow's coils (#922) among it, then drowning, the limpets' cures, which say how to get out of it, the air
     * left, what holds the lava off, a brick about to let it in (#715), what the limpets have done, the leaks' causes,
     * a blow that slowing down still saves the hull from, the Undertow's throw and its pull, the ground ahead, a
     * cracked seal that holds, gas, a tank that is running out, crust that shuts the way home, and what only slows the
     * pod. A line is a warning ({@link Kind#ALERT}) by being here, so none is without a place in the order.
     */
    public static final List<String> URGENCY = List.of(
            "hud.deepcharter.pod.burning",
            "hud.deepcharter.pod.glaze_spent",
            "hud.deepcharter.pod.coolant_dry",
            "hud.deepcharter.pod.lining_weeps",
            "hud.deepcharter.pod.lining_weeps_dry",
            "hud.deepcharter.pod.lining_weeps_seen",
            "hud.deepcharter.pod.lining_weeps_alone",
            "hud.deepcharter.pod.lining_weeps_ask",
            "hud.deepcharter.pod.lining_weeps_watch",
            "hud.deepcharter.pod.undertow_crushes",
            "hud.deepcharter.pod.undertow_dry",
            "hud.deepcharter.pod.undertow_coils",
            "hud.deepcharter.pod.drowning",
            "hud.deepcharter.pod.limpets_fix_hot",
            "hud.deepcharter.pod.limpets_fix_dry",
            "hud.deepcharter.pod.limpets_fix_hand",
            "hud.deepcharter.pod.limpets_fix_arm",
            "hud.deepcharter.pod.limpets_fix_room",
            "hud.deepcharter.pod.limpets_fix_refuel",
            "hud.deepcharter.pod.limpets_heating",
            "hud.deepcharter.pod.limpets_dry",
            "hud.deepcharter.pod.air_left",
            "hud.deepcharter.pod.glaze_holding",
            "hud.deepcharter.pod.coolant_priming",
            "hud.deepcharter.pod.lining_cracks",
            "hud.deepcharter.pod.lining_cracks_dry",
            "hud.deepcharter.pod.lining_cracks_seen",
            "hud.deepcharter.pod.lining_cracks_alone",
            "hud.deepcharter.pod.lining_cracks_ask",
            "hud.deepcharter.pod.lining_cracks_watch",
            "hud.deepcharter.pod.limpets_press",
            "hud.deepcharter.pod.limpets_eaten",
            "hud.deepcharter.pod.leak_hull",
            "hud.deepcharter.pod.leak_depth",
            "hud.deepcharter.pod.leak_too_deep",
            "hud.deepcharter.pod.leak_limpets",
            "hud.deepcharter.pod.limpets_crack",
            "hud.deepcharter.pod.limpets_next",
            "hud.deepcharter.pod.hard_landing",
            "hud.deepcharter.pod.undertow_gathers",
            "hud.deepcharter.pod.undertow_throws",
            "hud.deepcharter.pod.undertow_pulls",
            "hud.deepcharter.pod.undertow_drifts",
            "hud.deepcharter.pod.undertow_stirs",
            "hud.deepcharter.pod.lava_above",
            "hud.deepcharter.pod.void_below",
            "hud.deepcharter.pod.void_below_heavy",
            "hud.deepcharter.pod.crust_in_drop",
            "hud.deepcharter.pod.crust_in",
            "hud.deepcharter.pod.crust_ahead_drop",
            "hud.deepcharter.pod.crust_ahead",
            "hud.deepcharter.pod.limpets_hold",
            "hud.deepcharter.pod.seepage_bleeding",
            "hud.deepcharter.pod.seepage",
            "hud.deepcharter.pod.seepage_beside",
            "hud.deepcharter.pod.no_fuel_carried",
            "hud.deepcharter.pod.no_fuel_can",
            "hud.deepcharter.pod.no_fuel_bring",
            "hud.deepcharter.pod.stranded",
            "hud.deepcharter.pod.low_fuel_carried",
            "hud.deepcharter.pod.low_fuel_can",
            "hud.deepcharter.pod.drifter_alarm",
            "hud.deepcharter.pod.lattice_alarm",
            "hud.deepcharter.pod.lava_alarm",
            "hud.deepcharter.pod.overloaded_falls",
            "hud.deepcharter.pod.overloaded",
            "hud.deepcharter.pod.scab_shut",
            "hud.deepcharter.pod.scab_overhead",
            "hud.deepcharter.pod.scab_aside",
            "hud.deepcharter.pod.scab_no_fuel",
            "hud.deepcharter.pod.scab_too_heavy",
            "hud.deepcharter.pod.scab_pushing",
            "hud.deepcharter.pod.scab_push",
            "hud.deepcharter.pod.scab_push_back",
            "hud.deepcharter.pod.scab_drill",
            "hud.deepcharter.pod.scab_turn",
            "hud.deepcharter.pod.loose",
            "hud.deepcharter.pod.soot_limp",
            "hud.deepcharter.pod.brace_dry",
            "hud.deepcharter.pod.brace_dear",
            "hud.deepcharter.pod.brace_waits",
            "hud.deepcharter.pod.coolant_low",
            "hud.deepcharter.pod.coolant_low_one",
            "hud.deepcharter.pod.lining_dry");

    /**
     * The warnings of {@link #URGENCY} that cost no life or hull while they stand, and may stand for a whole climb: a
     * load, soot, a tank or a rack running low, a brace that waits. A transmission does not wait for these (#2752); it
     * waits for every other warning, a new one included.
     */
    private static final Set<String> PATIENT = Set.of(
            "hud.deepcharter.pod.no_fuel_carried",
            "hud.deepcharter.pod.no_fuel_can",
            "hud.deepcharter.pod.no_fuel_bring",
            "hud.deepcharter.pod.stranded",
            "hud.deepcharter.pod.low_fuel_carried",
            "hud.deepcharter.pod.low_fuel_can",
            "hud.deepcharter.pod.overloaded_falls",
            "hud.deepcharter.pod.overloaded",
            "hud.deepcharter.pod.loose",
            "hud.deepcharter.pod.soot_limp",
            "hud.deepcharter.pod.brace_dry",
            "hud.deepcharter.pod.brace_dear",
            "hud.deepcharter.pod.brace_waits",
            "hud.deepcharter.pod.coolant_low",
            "hud.deepcharter.pod.coolant_low_one",
            "hud.deepcharter.pod.lining_dry");

    /**
     * The kind of each line of the readout, by its lang key: the standing values and the notes named here, and every
     * warning of {@link #URGENCY}. A line with a key in neither fails the readout, so a new line must say what it is.
     */
    public static final Map<String, Kind> KINDS = kinds(Map.ofEntries(
            Map.entry("hud.deepcharter.pod.hull", Kind.BASE),
            Map.entry("hud.deepcharter.pod.fuel", Kind.BASE),
            Map.entry("hud.deepcharter.pod.cargo", Kind.BASE),
            Map.entry("hud.deepcharter.pod.depth", Kind.BASE),
            Map.entry("hud.deepcharter.pod.burns_pump", Kind.BASE),
            Map.entry("hud.deepcharter.pod.burns_solid", Kind.BASE),
            Map.entry("hud.deepcharter.pod.tally_cargo", Kind.BASE),
            Map.entry("hud.deepcharter.pod.spoil", Kind.INFO),
            Map.entry("hud.deepcharter.pod.liner", Kind.INFO),
            Map.entry("hud.deepcharter.pod.lining_crack", Kind.INFO),
            Map.entry("hud.deepcharter.pod.lining_lid", Kind.INFO),
            Map.entry("hud.deepcharter.pod.lining_lava", Kind.INFO),
            Map.entry("hud.deepcharter.pod.lining_ring", Kind.INFO),
            Map.entry("hud.deepcharter.pod.lining_mouth", Kind.INFO),
            Map.entry("hud.deepcharter.pod.fitter_covers", Kind.INFO),
            Map.entry("hud.deepcharter.pod.fitter_watches", Kind.INFO),
            Map.entry("hud.deepcharter.pod.pressing", Kind.INFO),
            Map.entry("hud.deepcharter.pod.soot", Kind.INFO),
            Map.entry("hud.deepcharter.pod.sprint", Kind.INFO),
            Map.entry("hud.deepcharter.pod.water_drag", Kind.INFO),
            Map.entry("hud.deepcharter.pod.brace_working", Kind.INFO),
            Map.entry("hud.deepcharter.pod.coolant", Kind.INFO),
            Map.entry("hud.deepcharter.pod.coolant_one", Kind.INFO),
            Map.entry("hud.deepcharter.pod.limpets_still", Kind.INFO),
            Map.entry("hud.deepcharter.pod.undertow_sheltered", Kind.INFO),
            Map.entry("hud.deepcharter.pod.more", Kind.INFO)));

    private static Map<String, Kind> kinds(Map<String, Kind> calm) {
        Map<String, Kind> kinds = new HashMap<>(calm);
        for (String warning : URGENCY) {
            if (calm.containsKey(warning)) {
                throw new IllegalStateException(warning + " is in URGENCY and among the calm lines");
            }
            if (kinds.put(warning, Kind.ALERT) != null) {
                throw new IllegalStateException(warning + " is in URGENCY twice");
            }
        }
        if (calm.containsValue(Kind.ALERT)) {
            throw new IllegalStateException("A warning is listed in PodStatusHud.URGENCY, which ranks it: " + calm);
        }
        return Map.copyOf(kinds);
    }

    /** A line of the readout and the colour it is drawn in. */
    public record Line(Component text, int color) {
        /**
         * The kind of a line from its key in {@link #KINDS}; a line of plain text is a note. A plate too long for its
         * room drops notes from the end up and asks each row it passes for its kind, so every line must have one
         * (#1457: a burning, stranded pod on a 320 wide GUI crashed the game here).
         */
        public Kind kind() {
            if (!(text.getContents() instanceof TranslatableContents contents)) {
                return Kind.INFO;
            }
            Kind kind = KINDS.get(contents.getKey());
            if (kind == null) {
                throw new IllegalStateException(
                        "The readout line " + contents.getKey() + " has no kind in PodStatusHud.KINDS");
            }
            return kind;
        }

        /** Whether {@code other} says more of the same thing, so that neither is shown without the other (#931). */
        boolean belongsTo(Line other) {
            return this == other || (isOfLid() && other.isOfLid());
        }

        private boolean isOfLid() {
            return text.getContents() instanceof TranslatableContents contents
                    && contents.getKey().startsWith("hud.deepcharter.pod.scab_");
        }

        /** Whether this is a warning that costs life or hull: an {@link Kind#ALERT} that is not {@link #PATIENT}. */
        public boolean threatens() {
            return kind() == Kind.ALERT
                    && text.getContents() instanceof TranslatableContents contents
                    && !PATIENT.contains(contents.getKey());
        }

        boolean hasKey(String key) {
            return text.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals(key);
        }

        /** Where the line stands in {@link #URGENCY}, 0 the most urgent; a line that is no warning comes after all. */
        public int urgencyRank() {
            if (kind() != Kind.ALERT) {
                return URGENCY.size();
            }
            String key = ((TranslatableContents) text.getContents()).getKey();
            return URGENCY.indexOf(key);
        }
    }

    /** Every line the pilot's readout shows now, in the order it is drawn: the plain HUD's text and the cockpit's plate show the same. */
    public static List<Line> readout(LocalPlayer player, PodEntity pod) {
        HudLook look = HudLook.current();
        List<Line> readout = new ArrayList<>(statusLines(pod));
        // Over the hull's line, which comes and goes with each spit.
        crackLine(player, pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        sprintLine(pod).ifPresent(line -> readout.add(new Line(line, look.podSprintColor())));
        burningLine(pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        refuelLine(player, pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        overloadedLine(pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        looseLine(pod).ifPresent(line -> readout.add(new Line(line, look.podHardLandingColor())));
        undertowLine(pod)
                .ifPresent(line -> readout.add(new Line(
                        line,
                        new Line(line, 0).kind() == Kind.ALERT ? look.podHardLandingColor() : look.podLinerColor())));
        leakLine(pod).ifPresent(line -> readout.add(new Line(line, look.podHardLandingColor())));
        limpetLines(pod).forEach(line -> readout.add(new Line(line, look.podHardLandingColor())));
        lidLines(player, pod).forEach(line -> readout.add(new Line(line, look.podHardLandingColor())));
        airLine(player, pod).ifPresent(line -> readout.add(new Line(line, airColor(player, look))));
        glazeLine(pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        coolantBurnLine(pod).ifPresent(line -> readout.add(new Line(line, look.podBurningColor())));
        drifterAlarmLine(pod).ifPresent(line -> readout.add(new Line(line, look.podHardLandingColor())));
        linerLine(pod).ifPresent(line -> readout.add(new Line(line, look.podLinerColor())));
        waterLine(pod).ifPresent(line -> readout.add(new Line(line, look.podLinerColor())));
        coolantLine(pod)
                .ifPresent(line -> readout.add(new Line(
                        line, new Line(line, 0).kind() == Kind.ALERT ? look.podBurningColor() : look.podLinerColor())));
        sounderLines(pod).forEach(line -> readout.add(new Line(line, look.podSounderColor())));
        CrustLines crust = crustLines(pod, resting(player, pod));
        crust.lines().forEach(line -> readout.add(new Line(line, look.podHardLandingColor())));
        voidBelowLine(pod, crust).ifPresent(line -> readout.add(new Line(line, look.podHardLandingColor())));
        liningLine(pod).ifPresent(line -> readout.add(new Line(line, look.podLiningColor())));
        fitterLine(pod)
                .ifPresent(line -> readout.add(
                        new Line(line, PodFitter.of(pod).above() ? look.podLiningDryColor() : look.podLiningColor())));
        pressLine(pod).ifPresent(line -> readout.add(new Line(line, look.podLiningColor())));
        outOfBrickLine(pod).ifPresent(line -> readout.add(new Line(line, look.podLiningDryColor())));
        hardLandingLine(pod).ifPresent(line -> readout.add(new Line(line, look.podHardLandingColor())));
        return readout;
    }

    /** The readout as it is drawn: its rows and the box they cover, top left. */
    private record Block(List<CockpitHud.Row> rows, HudKeepClear.Rect box) {}

    /** What a readout beside chat is fitted from: two that are equal fit alike. */
    private record Fit(
            List<CockpitHud.Row> rows,
            List<String> reads,
            List<Integer> widths,
            int top,
            int floor,
            int guiWidth,
            Optional<HudKeepClear.Rect> altimeter,
            HudLook look,
            CockpitLook cockpit) {}

    private record Fitted(Fit fit, Optional<Block> block) {}

    private static @Nullable Fitted lastFitted;

    /**
     * The plain readout on a GUI {@code guiWidth} x {@code guiHeight}: a pilot's pod and no cockpit on this GUI; empty
     * otherwise. What is drawn and what is kept clear are this one box. It gives way where chat's lines reach it.
     */
    private static Optional<Block> block(Minecraft client, int guiWidth, int guiHeight) {
        return whole(client, guiWidth, guiHeight)
                .flatMap(whole -> ChatKeepsClear.showing(client, guiHeight)
                        .filter(whole.box()::overlaps)
                        .map(chat -> aboveChat(client, whole.rows(), chat, guiWidth, guiHeight))
                        .orElseGet(() -> Optional.of(whole)));
    }

    /** {@link #block} with every line, one to a row, whatever chat shows. */
    private static Optional<Block> whole(Minecraft client, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        if (player == null
                || !(player.getVehicle() instanceof PodEntity pod)
                || !PodSeat.showsPodStatus(pod, player)
                || CockpitHud.seated(client, guiWidth, guiHeight).isPresent()) {
            return Optional.empty();
        }
        List<CockpitHud.Row> rows =
                readout(player, pod).stream().map(CockpitHud.Row::of).toList();
        return Optional.of(
                block(client, rows, HudTop.margin(client) + HudLook.current().podStatusMargin()));
    }

    /**
     * {@code rows} fitted to the room above {@code chat}; empty when no row fits there, which a player reaches with a
     * window shrunk under 240 GUI pixels high, or a large top margin, and chat open. The draw, the keep-clear list and
     * the line above the item bar all ask each frame, so the last answer is kept while its inputs stay the same.
     */
    private static Optional<Block> aboveChat(
            Minecraft client, List<CockpitHud.Row> rows, HudKeepClear.Rect chat, int guiWidth, int guiHeight) {
        // What the lines read and how wide they are too: a rebound key, or a new font, changes either without making
        // a line unequal to the one before, and a line keeps the glyphs it was first drawn with.
        Fit fit = new Fit(
                rows,
                rows.stream()
                        .flatMap(row -> row.cells().stream())
                        .map(cell -> cell.line().text().getString())
                        .toList(),
                rows.stream()
                        .map(row -> row.width(client.font, CockpitLook.current()))
                        .toList(),
                HudTop.margin(client) + HudLook.current().podStatusMargin(),
                chat.y(),
                guiWidth,
                BreachHud.altimeterBox(client, guiWidth, guiHeight),
                HudLook.current(),
                CockpitLook.current());
        Fitted last = lastFitted;
        if (last == null || !last.fit().equals(fit)) {
            last = new Fitted(fit, aboveChat(client, fit));
            lastFitted = last;
        }
        return last.block();
    }

    /**
     * The altimeter hangs at the top centre: no rows are put side by side under it. Where the first row is still too
     * long to pass it, as the one row an open chat leaves may be, the readout starts below it if chat leaves a row
     * there.
     */
    private static Optional<Block> aboveChat(Minecraft client, Fit fit) {
        if (fit.floor() - fit.top() < client.font.lineHeight) {
            return Optional.empty();
        }
        Block block = fitted(client, fit, fit.top());
        return Optional.of(fit.altimeter()
                .filter(passed -> firstRow(client, block).overlaps(passed))
                .map(HudKeepClear.Rect::bottom)
                .filter(below -> below + client.font.lineHeight <= fit.floor())
                .map(below -> fitted(client, fit, below))
                .orElse(block));
    }

    /** The box of {@code block}'s first row alone, the one row level with the altimeter. */
    private static HudKeepClear.Rect firstRow(Minecraft client, Block block) {
        return new HudKeepClear.Rect(
                "first row",
                block.box().x(),
                block.box().y(),
                block.rows().getFirst().width(client.font, CockpitLook.current()),
                client.font.lineHeight);
    }

    /** The fit's rows from {@code top} down to its floor: those that have no room give way. */
    private static Block fitted(Minecraft client, Fit fit, int top) {
        HudLook look = fit.look();
        CockpitLook cockpit = fit.cockpit();
        int pitch = CockpitHud.rowPitch(client.font);
        int maxRows = Math.max(1, (fit.floor() - top + look.podStatusLineGap()) / pitch);
        int across = fit.guiWidth() - 2 * look.podStatusMargin();
        return block(
                client,
                CockpitHud.fitting(fit.rows(), maxRows, client.font, cockpit, row -> {
                    int y = top + row * pitch;
                    return fit.altimeter()
                            .filter(box -> y < box.bottom() && box.y() < y + client.font.lineHeight)
                            .map(box -> box.x() - cockpit.warningGap() - look.podStatusMargin())
                            .orElse(across);
                }),
                top);
    }

    /** {@code rows} drawn from {@code top} down, and their box. */
    private static Block block(Minecraft client, List<CockpitHud.Row> rows, int top) {
        HudLook look = HudLook.current();
        CockpitLook cockpit = CockpitLook.current();
        int widest = rows.stream()
                .mapToInt(row -> row.width(client.font, cockpit))
                .max()
                .orElse(0);
        return new Block(
                rows,
                new HudKeepClear.Rect(
                        "pod readout",
                        look.podStatusMargin(),
                        top,
                        widest,
                        rows.size() * CockpitHud.rowPitch(client.font) - look.podStatusLineGap()));
    }

    /** The box the plain readout covers now on a GUI {@code guiWidth} x {@code guiHeight}; empty when not drawn. */
    public static Optional<HudKeepClear.Rect> box(Minecraft client, int guiWidth, int guiHeight) {
        return block(client, guiWidth, guiHeight).map(Block::box);
    }

    /**
     * The box the plain readout would cover with no chat to give way to: the line above the item bar steps aside by it
     * ({@link ActionBarStepsAside}), so it does not drop back onto the chat the readout has just made room for.
     */
    static Optional<HudKeepClear.Rect> wholeBox(Minecraft client, int guiWidth, int guiHeight) {
        return whole(client, guiWidth, guiHeight).map(Block::box);
    }

    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        box(client, guiWidth, guiHeight).ifPresent(into::add);
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        Optional<Block> block = block(client, graphics.guiWidth(), graphics.guiHeight());
        if (block.isEmpty()) {
            return;
        }
        int y = block.get().box().y();
        CockpitLook cockpit = CockpitLook.current();
        for (CockpitHud.Row row : block.get().rows()) {
            int x = block.get().box().x();
            for (CockpitHud.Cell cell : row.cells()) {
                // What vanilla draws for a Component, asked for here so a test sees the glyphs: a Component keeps them
                // until the language changes, and getString resolves afresh.
                graphics.text(
                        client.font,
                        cell.line().text().getVisualOrderText(),
                        x,
                        y,
                        cell.line().color());
                x += cell.width(client.font, cockpit) + row.gap(cockpit);
            }
            y += CockpitHud.rowPitch(client.font);
        }
    }
}
