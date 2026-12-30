package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What one upgrade changes about what a pod can do (#2316), over a whole layer.
 *
 * @param haul    the change in dollars a minute, as a share
 * @param reach   the change in how deep the pod gets and comes back on its tank, as a share
 * @param survive the change in how many dives' harm the hull takes, as a share; 0 where nothing harms it
 */
record Effect(double haul, double reach, double survive) {
    /** What {@code ground} becomes when a pod goes from {@code before} to {@code after}. */
    static Effect of(RealPods.Fit before, RealPods.Fit after, Digging.Ground ground) {
        Digging.Work was = Digging.wholeLayer(before, ground);
        Digging.Work is = Digging.wholeLayer(after, ground);
        return new Effect(
                (is.dollarsAMinute() - was.dollarsAMinute()) / Math.abs(was.dollarsAMinute()),
                reachBlocks(after.stats(), ground.pilot()) / reachBlocks(before.stats(), ground.pilot()) - 1,
                was.harm() == 0 || is.harm() == 0
                        ? 0
                        : after.stats().maxHull() / is.harm() / (before.stats().maxHull() / was.harm()) - 1);
    }

    /** Blocks of open shaft that the pod drives down and climbs again, with a stock bay of the commonest ore aboard. */
    static double reachBlocks(PodStats stats, Pilot pilot) {
        float load = PodStats.base().cargoSlots() * OreType.IRONIUM.mass();
        double down = EarlyRunModel.driveDownLitres(stats, 1000) / 1000;
        double up = Dive.upSeconds(stats, 1, load) * (stats.movingLitresPerSecond() + stats.idleLitresPerSecond());
        return (1 - pilot.get(Assumption.SPARE_TANK)) * stats.tankLitres() / (down + up);
    }

    /** The largest of the three. */
    double most() {
        return Math.max(haul, Math.max(reach, survive));
    }

    /** The smallest of the three. */
    double least() {
        return Math.min(haul, Math.min(reach, survive));
    }

    /** Each ability at the better of the two. */
    Effect orBetter(Effect other) {
        return new Effect(Math.max(haul, other.haul), Math.max(reach, other.reach), Math.max(survive, other.survive));
    }

    /** True when {@code other} gives at least as much of everything and more of something. */
    boolean isUnder(Effect other) {
        return haul <= other.haul
                && reach <= other.reach
                && survive <= other.survive
                && haul + reach + survive < other.haul + other.reach + other.survive;
    }

    /** Whole percents, and a tenth more finely near the line that an upgrade has to reach. */
    static String percent(double share) {
        double percent = share * 100;
        if (Math.abs(percent) < 0.05) {
            return "0%";
        }
        return String.format(Locale.ROOT, Math.abs(percent) < 10 ? "%+.1f%%" : "%+.0f%%", percent);
    }

    String words() {
        return "haul %s, reach %s, survive %s".formatted(percent(haul), percent(reach), percent(survive));
    }

    /**
     * What {@link #stated} covers, by name: a thing with all its tiers stated without a tier ({@code scanner}), one
     * tier alone with it ({@code coolant 3}).
     */
    static List<String> allStated() {
        Map<String, List<Buy>> things =
                Buy.all().stream().collect(Collectors.groupingBy(buy -> buy.id().replaceFirst(" \\d+$", "")));
        return things.entrySet().stream()
                .flatMap(thing ->
                        thing.getValue().stream().allMatch(buy -> stated(buy).isPresent())
                                ? Stream.of(thing.getKey())
                                : thing.getValue().stream()
                                        .filter(buy -> stated(buy).isPresent())
                                        .map(Buy::id))
                .sorted()
                .toList();
    }

    /**
     * What a track gives that the model cannot put a number on, in words; empty for one that it measures. A better
     * tier of these counts as a payoff because its own number is better, and the report says that it is not measured.
     */
    static Optional<String> stated(Buy buy) {
        return switch (buy) {
            case Buy.Part part
            when part.track() == ComponentTrack.COOLANT && part.tier() == 3 ->
                // A tier 2 rack quenches all the lava that a dive here opens. In the bore bot some got past it, and
                // almost none past tier 3, which looks two slabs further.
                Optional.of("lava past the next slab");
            // It patches a hull for the crust, and no dive here crosses one. The better ones are for the beat (#2813).
            case Buy.Part part
            when part.track() == ComponentTrack.BRACE && part.tier() == 1 -> Optional.of("the breach crust");
            case Buy.Part part ->
                switch (part.track()) {
                    case MAP_MEMORY,
                            MAP_ABOVE,
                            MAP_OUTLINES,
                            MAP_CREW,
                            MAP_XRAY,
                            SCANNER,
                            LIGHTS,
                            CONSOLE,
                            LOCATOR,
                            LISTENER,
                            RETURN_GAUGE,
                            FOSSIL_SENSOR -> Optional.of("sight");
                    case STRONGBOX -> Optional.of("keeping");
                    // It feeds a liner and a shield here, and the pilot's own lining and building, which are not.
                    case SPOIL_HOPPER -> Optional.of("slag brick");
                    // It drills crystal slower so that less of it is heard. The model's pilot waits a Listener out in
                    // silence either way, and what it reads as safety is only the rock a slower drill never meets.
                    case DAMPED_HEAD -> Optional.of("quiet");
                    // It stuns what comes for somebody else, and the model's pilot flies alone.
                    case SONAR_BURST -> Optional.of("a crew's safety");
                    case DRILL,
                            HULL,
                            BRACE,
                            ENGINE,
                            FUEL_TANK,
                            RADIATOR,
                            CARGO_BAY,
                            BRICK_RACK,
                            BRICK_PRESS,
                            LINER,
                            SOUNDER,
                            HEAT_SHIELD,
                            COOLANT -> Optional.empty();
                };
            case Buy.Suit suit -> Optional.of("time on foot");
            case Buy.Tool tool -> Optional.of("a use of its own");
            // The one whose wreck lies in the last built layer has none below to be worth it in, so it is held to
            // what it does there (#2550).
            case Buy.Restore restore ->
                restore.fromLayer() == CampaignBands.lastLayer() ? Optional.empty() : Optional.of("the next layer");
        };
    }
}
