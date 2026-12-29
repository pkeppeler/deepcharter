package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.creature.listener.ListenerTuning;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.pod.ListeningTuning;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodBraceTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodHeatShieldTuning;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A figure a track's tier sets, worked out the way gameplay works it out: the one model of per-tier figures that the
 * upgrade terminal's gains (#1440) and the handbook's spec sheets both read, so the two cannot drift. A track that
 * moves a pod stat has one figure for each of its {@link PodComponents#axes} ({@link #of(PartAxis)}), read through
 * {@link PodComponents#axisAt}; any other track has one figure from its own tuning. The first figure of a track is
 * the one its spec sheet rates it by.
 *
 * <p>Each figure has a phrase ({@code screen.deepcharter.upgrade.stat.<id>}) and a unit
 * ({@code screen.deepcharter.upgrade.unit.<unit>}), so a retune changes the numbers shown and never leaves them stale.
 * The spoil hopper has no figure: it keeps spoil, and has one tier.
 */
public enum UpgradeStat {
    DRILL_SPEED(
            ComponentTrack.DRILL,
            Shown.RISE,
            Unit.TIMES,
            tier -> PodStats.base().ticksPerHardness()
                    / PodComponents.axisAt(ComponentTrack.DRILL, PartAxis.DRILL_TIME, tier)),
    HULL(ComponentTrack.HULL, Shown.CHANGE, Unit.HP, axis(ComponentTrack.HULL, PartAxis.MAX_HULL)),
    /**
     * What the engine lifts ({@link PodLoad#engineLiftTenths}), to a tenth as the part's tooltip and the terminal's
     * engine rows write it: lift comes from engine power, so this is the figure of that axis. It has no unit, as an
     * ore's mass and the cockpit's LOAD gauge have none.
     */
    LIFT(ComponentTrack.ENGINE, Shown.CHANGE, Unit.PLAIN, tier -> PodLoad.engineLiftTenths(tier) / 10f),
    SPEED(ComponentTrack.ENGINE, Shown.RISE, Unit.PLAIN, axis(ComponentTrack.ENGINE, PartAxis.HORIZONTAL_SPEED)),
    TANK(ComponentTrack.FUEL_TANK, Shown.CHANGE, Unit.LITRES, axis(ComponentTrack.FUEL_TANK, PartAxis.TANK_LITRES)),
    CARGO(ComponentTrack.CARGO_BAY, Shown.CHANGE, Unit.SLOTS, axis(ComponentTrack.CARGO_BAY, PartAxis.CARGO_SLOTS)),
    /** The share of its weight that ore in the bay puts on the rotor (#2267): the frame of a big bay bears the rest. */
    ORE_WEIGHT(ComponentTrack.CARGO_BAY, Shown.CHANGE, Unit.SHARE, tier -> UpgradeTuning.DEFAULT.oreWeightShare(tier)),
    HEAT_DAMAGE(
            ComponentTrack.RADIATOR,
            Shown.CHANGE,
            Unit.SHARE,
            tier -> UpgradeTuning.DEFAULT.ratio(ComponentTrack.RADIATOR, tier)),
    SCAN_DEPTH(ComponentTrack.SCANNER, Shown.CHANGE, Unit.METRES, tier ->
            (float) ScannerTuning.DEFAULT.area(tier).down()),
    /** Blocks each side the scanner reaches (#1507): a tier the cockpit window crops shows its gain here. */
    SCAN_WIDTH(ComponentTrack.SCANNER, Shown.CHANGE, Unit.METRES, tier ->
            (float) ScannerTuning.DEFAULT.area(tier).halfWidth()),
    LIGHT(ComponentTrack.LIGHTS, Shown.CHANGE, Unit.PLAIN, tier ->
            (float) Math.round(UpgradeTuning.DEFAULT.value(ComponentTrack.LIGHTS, tier))),
    SIGNAL_REACH(
            ComponentTrack.CONSOLE,
            Shown.CHANGE,
            Unit.SHARE,
            tier -> UpgradeTuning.DEFAULT.ratio(ComponentTrack.CONSOLE, tier)),
    /** The slag bricks the rack holds (#2311). */
    RACK_BRICKS(ComponentTrack.BRICK_RACK, Shown.CHANGE, Unit.BRICKS, tier -> (float) PodLining.rackSize(tier)),
    /** The slag bricks one press of the button makes (#2508). */
    PRESS_BATCH(ComponentTrack.BRICK_PRESS, Shown.CHANGE, Unit.BRICKS, tier -> (float) PodPressTuning.DEFAULT.batch()),
    LINER_RING(ComponentTrack.LINER, Shown.CHANGE, Unit.SLABS, tier ->
            (float) PodLinerTuning.DEFAULT.tier(tier).ringEverySlabs()),
    SOUNDER_DEPTH(ComponentTrack.SOUNDER, Shown.CHANGE, Unit.SLABS, tier ->
            (float) PodSounderTuning.DEFAULT.tier(tier).slabsBelow()),
    BRACE_PATCH(ComponentTrack.BRACE, Shown.CHANGE, Unit.HP, tier -> PodBraceTuning.DEFAULT.hullPerOre()),
    /** The hull that a beat of layer 7 takes from a drill that turns in it (#2813), of the thickest hull. */
    BRACE_BEAT(ComponentTrack.BRACE, Shown.CHANGE, Unit.HP, tier -> BeatTuning.DEFAULT.jar(tier, Float.MAX_VALUE)),
    BRICK_HULL(
            ComponentTrack.HEAT_SHIELD,
            Shown.CHANGE,
            Unit.HP,
            tier -> PodHeatShieldTuning.DEFAULT.tier(tier).hullPerBrick()),
    /** The share of a gas blast that the shield soaks with its bricks (#2267). */
    GAS_SOAKED(
            ComponentTrack.HEAT_SHIELD,
            Shown.CHANGE,
            Unit.SHARE,
            tier -> PodHeatShieldTuning.DEFAULT.tier(tier).gasShare()),
    /** The canisters the coolant system's rack holds (#1666): the pump fills it. */
    COOLANT_CANISTERS(ComponentTrack.COOLANT, Shown.CHANGE, Unit.CANISTERS, tier ->
            (float) PodCoolantTuning.DEFAULT.tier(tier).canisters()),
    /**
     * The seconds lava burns the hull before the coolant system's nozzles fire (#1666): the hull a contact still
     * costs, which a pilot would otherwise take for a part that does nothing.
     */
    COOLANT_PRIME(
            ComponentTrack.COOLANT,
            Shown.CHANGE,
            Unit.SECONDS,
            tier -> PodCoolantTuning.DEFAULT.tier(tier).primeTicks() / 20f),
    /** The slabs of the bore ahead whose lava the coolant system quenches before the drill opens them. */
    COOLANT_AHEAD(ComponentTrack.COOLANT, Shown.CHANGE, Unit.PLAIN, tier ->
            (float) PodCoolantTuning.DEFAULT.tier(tier).slabsAhead()),
    LOCATOR_RANGE(
            ComponentTrack.LOCATOR, Shown.CHANGE, Unit.METRES, tier -> (float) WreckTuning.DEFAULT.locatorRange(tier)),
    /** How far the passive listener hears a moving creature (#1028): one tier, so the terminal reads it as new. */
    LISTEN_RANGE(
            ComponentTrack.LISTENER, Shown.CHANGE, Unit.METRES, tier -> (float) ListeningTuning.DEFAULT.rangeBlocks()),
    /** The colony strongbox's locked slots (#1878). */
    STRONGBOX_SLOTS(ComponentTrack.STRONGBOX, Shown.CHANGE, Unit.SLOTS, tier -> (float) PodStrongbox.SLOTS),
    /** How far the passive listener hears with the fossil sensor fitted (#1878). */
    SENSOR_RANGE(ComponentTrack.FOSSIL_SENSOR, Shown.CHANGE, Unit.METRES, tier ->
            (float) ListeningTuning.DEFAULT.sensorRangeBlocks()),
    /**
     * How far over the return mark the gauge warns (#1275): tier 1 draws the mark and warns nothing ahead of it, tier 2
     * chimes at {@code FuelTuning.Return#chimeHeadroom} over it.
     */
    RETURN_WARNING(
            ComponentTrack.RETURN_GAUGE,
            Shown.CHANGE,
            Unit.SHARE,
            tier -> tier >= 2 ? FuelTuning.DEFAULT.returnGauge().chimeHeadroom() : 0f),
    /** How far crystal rings under the damped head (#928). */
    CRYSTAL_RING(ComponentTrack.DAMPED_HEAD, Shown.CHANGE, Unit.METRES, tier ->
            (float) ListenerTuning.DEFAULT.ringing().damped()),
    /** How far off the sonar burst stuns a Listener (#928). */
    BURST_REACH(ComponentTrack.SONAR_BURST, Shown.CHANGE, Unit.METRES, tier ->
            (float) SonarBurstTuning.DEFAULT.stunBlocks());

    /**
     * How a gain reads: as a rise in percent ("DRILL SPEED +43%"), only for a figure that grows with the tier, or as
     * the figure before and after ("TANK 13 -> 17 L").
     */
    private enum Shown {
        RISE,
        CHANGE
    }

    /**
     * How a figure is written. A share is a fraction, written as a percent. A unit that is a word after the number
     * ({@code word}) is written once, after the figure a gain goes to: "TANK 13 -> 17 L".
     */
    private enum Unit {
        PLAIN(false),
        TIMES(false),
        SHARE(false),
        LITRES(true),
        SLOTS(true),
        BRICKS(true),
        CANISTERS(true),
        SECONDS(true),
        SLABS(true),
        METRES(true),
        HP(true);

        private final boolean word;

        Unit(boolean word) {
            this.word = word;
        }

        String key() {
            return "screen.deepcharter.upgrade.unit." + name().toLowerCase(Locale.ROOT);
        }
    }

    private final ComponentTrack track;
    private final Shown shown;
    private final Unit unit;
    /** The figure at a tier with a part: never asked for tier 0 of a track with no stock part. */
    private final IntFunction<Float> value;

    UpgradeStat(ComponentTrack track, Shown shown, Unit unit, IntFunction<Float> value) {
        this.track = track;
        this.shown = shown;
        this.unit = unit;
        this.value = value;
    }

    private static IntFunction<Float> axis(ComponentTrack track, PartAxis axis) {
        return tier -> PodComponents.axisAt(track, axis, tier);
    }

    /** The figure of a pod stat a part moves. A new axis fails to compile until it has one. */
    public static UpgradeStat of(PartAxis axis) {
        return switch (axis) {
            case DRILL_TIME -> DRILL_SPEED;
            case MAX_HULL -> HULL;
            case ENGINE_POWER -> LIFT;
            case HORIZONTAL_SPEED -> SPEED;
            case TANK_LITRES -> TANK;
            case CARGO_SLOTS -> CARGO;
        };
    }

    /**
     * The figures of {@code track}, one for each axis it moves and then those of its own tuning: the first is its spec
     * sheet's.
     */
    public static List<UpgradeStat> of(ComponentTrack track) {
        return Stream.concat(
                        PodComponents.axes(track).stream().map(UpgradeStat::of),
                        Arrays.stream(values()).filter(stat -> stat.track == track))
                .distinct()
                .toList();
    }

    /** Whether only some tiers of the figure's track change it: the others leave it as it is without their part. */
    private boolean someTiersOnly() {
        return this == ORE_WEIGHT || this == GAS_SOAKED;
    }

    /** False for a figure that only some tiers of its track change, between two that do not: a gain leaves it out. */
    private boolean moves(int from, int to) {
        return !someTiersOnly() || !value(to).orElseThrow().equals(value(from).orElse(0f));
    }

    /**
     * The figure that {@code tier} of {@code track} has besides its first and tier 1 does not (#2267), for the spec
     * sheet's row of that tier: the ore weight that a big bay leaves, the gas that the top heat shield soaks.
     */
    public static Optional<UpgradeStat> extra(ComponentTrack track, int tier) {
        return of(track).stream()
                .filter(stat -> stat.someTiersOnly() && stat.moves(1, tier))
                .findFirst();
    }

    /** The lang key of the figure's phrase, such as "LIFT". */
    public String phraseKey() {
        return "screen.deepcharter.upgrade.stat." + name().toLowerCase(Locale.ROOT);
    }

    /** The lang key of the figure's unit, a template with the number in it, such as "%s L". */
    public String unitKey() {
        return unit.key();
    }

    /** The figure with a part of {@code tier} fitted (0: the stock part), or empty where the track has no part. */
    public Optional<Float> value(int tier) {
        if (tier == 0 && !UpgradeTuning.DEFAULT.hasStock(track)) {
            return Optional.empty();
        }
        return Optional.of(value.apply(tier));
    }

    /**
     * The figure at {@code tier} as both the terminal and the spec sheet write it, without its unit: a share as a
     * percent, to two places at most and with no trailing ".0".
     */
    public String figure(int tier) {
        return figure(tier, 1f);
    }

    /**
     * {@link #figure(int)} times {@code scale}, what the pod's chassis makes of it ({@link
     * ChassisLean#of(UpgradeStat)}): a rescue tug's tank holds a share of a Mole's (#1627), a Hauler's hull is
     * thicker (#2550).
     */
    public String figure(int tier, float scale) {
        float number =
                scale * value(tier).orElseThrow(() -> new IllegalArgumentException(name() + " has no part at tier 0"));
        float scaled = unit == Unit.SHARE ? number * 100f : number;
        float rounded = Math.round(scaled * 100f) / 100f;
        return rounded == Math.rint(rounded) ? Long.toString((long) rounded) : Float.toString(rounded);
    }

    /**
     * What going from a part of {@code from} to one of {@code to} does to this figure, such as "TANK 13 -> 17 L", with
     * the figures times {@code scale}.
     */
    private Component gain(int from, int to, float scale) {
        Component phrase = Component.translatable(phraseKey());
        Optional<Float> before = value(from);
        if (before.isEmpty()) {
            return Component.translatable("screen.deepcharter.upgrade.gain.new", phrase, written(to, scale));
        }
        if (shown == Shown.RISE) {
            float after = value(to).orElseThrow();
            float rise = after / before.get() - 1f;
            return Component.translatable(
                    "screen.deepcharter.upgrade.gain.rise",
                    phrase,
                    Component.translatable(Unit.SHARE.key(), "+" + Math.round(rise * 100f)));
        }
        Object start = unit.word ? figure(from, scale) : written(from, scale);
        return Component.translatable("screen.deepcharter.upgrade.gain.change", phrase, start, written(to, scale));
    }

    /**
     * The gains of every figure of {@code track} from a part of {@code from} to one of {@code to}, in one line, on a
     * chassis of {@code lean}.
     */
    public static Component gains(ComponentTrack track, int from, int to, ChassisLean lean) {
        MutableComponent line = Component.empty();
        List<UpgradeStat> stats = of(track);
        for (int i = 0; i < stats.size(); i++) {
            UpgradeStat stat = stats.get(i);
            if (!stat.moves(from, to)) {
                continue;
            }
            line.append(i == 0 ? "" : ", ").append(stat.gain(from, to, lean.of(stat)));
        }
        return line;
    }

    /** The figure at {@code tier}, times {@code scale}, with its unit, such as "9.1 L". */
    public Component written(int tier, float scale) {
        String figure = figure(tier, scale);
        return Component.translatable(one(figure) ? unitKey() + "_one" : unitKey(), figure);
    }

    /** Whether {@code figure}, as this figure writes it, takes the singular noun: a rack of one (#2785). */
    public boolean one(String figure) {
        return unit == Unit.CANISTERS && figure.equals("1");
    }
}
