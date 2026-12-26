package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.SpecSheet;
import io.github.pkeppeler.deepcharter.handbook.SpecSheets;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.ListeningTuning;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.upgrade.ChassisLean;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import io.github.pkeppeler.deepcharter.upgrade.TrackOffer;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1440: what the upgrade terminal says about each track. Every track has a description, every
 * stat a track moves has a phrase and a unit, the next tier's gain is the pod's own stat change, tier 1 is
 * offered over a stock part, a find set's track is locked, and the fitted tier is named.
 */
public class UpgradeOfferTest {
    /** A Mole: parts above tier 2 work as tier 2. */
    private static final int MOLE_CAP = 2;

    @GameTest
    public void everyTrackHasADescription(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            String key = "screen.deepcharter.upgrade.about." + track.id();
            if (!Language.getInstance().has(key)) {
                throw failure(helper, "the %s track has no description %s", track.id(), key);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void everyStatATrackMovesHasAPhraseAndAUnit(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.maxTier() > 1 && UpgradeStat.of(track).isEmpty()) {
                throw failure(helper, "the terminal sells tiers of %s, but no stat shows their gain", track.id());
            }
        }
        for (UpgradeStat stat : UpgradeStat.values()) {
            for (String key : List.of(stat.phraseKey(), stat.unitKey())) {
                if (!Language.getInstance().has(key)) {
                    throw failure(helper, "the stat %s has no line %s", stat, key);
                }
            }
        }
        helper.succeed();
    }

    /**
     * For each track that moves a pod stat: the gain the terminal shows for tier 2 over tier 1 is what the pod's stats
     * do when the part goes in.
     */
    @GameTest
    public void theNextTierGainIsThePodsOwnStatChange(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        CharterId owner = CharterId.random();
        PodComponents.register(pod, owner);
        for (ComponentTrack track : ComponentTrack.values()) {
            List<PartAxis> axes = PodComponents.axes(track);
            if (axes.isEmpty()) {
                continue;
            }
            PodComponents.install(pod, ComponentItems.mint(helper.getLevel().getServer(), track, 1, owner));
            PodStats first = PodStats.of(pod);
            PodComponents.install(pod, ComponentItems.mint(helper.getLevel().getServer(), track, 2, owner));
            PodStats second = PodStats.of(pod);
            List<String> expected = axes.stream()
                    .map(axis -> expectedGain(axis, pod, first, second))
                    .toList();
            String line = TrackOffer.of(pod(track, 1, 1), track)
                    .nextLine()
                    .orElseThrow()
                    .getString();
            String wanted = "TIER 2  " + String.join(", ", expected);
            if (!line.equals(wanted)) {
                throw failure(helper, "the %s track's next tier should read '%s', got '%s'", track.id(), wanted, line);
            }
        }
        // The issue's own example, from the stats.
        String tank = TrackOffer.of(pod(ComponentTrack.FUEL_TANK, 1, 1), ComponentTrack.FUEL_TANK)
                .nextLine()
                .orElseThrow()
                .getString();
        if (!tank.matches("TIER 2  TANK \\d+ -> \\d+ L")) {
            throw failure(helper, "the tank's gain should read in litres, got '%s'", tank);
        }
        // The scanner reads in metres of depth, as the scan does (ScannerTuning.area), not in the tuning's multiplier.
        String scanner = TrackOffer.of(pod(ComponentTrack.SCANNER, 1, 1), ComponentTrack.SCANNER)
                .nextLine()
                .orElseThrow()
                .getString();
        // And its reach each way (#1507), which the cockpit window crops from tier 3.
        String depth = "TIER 2  SCAN DEPTH " + ScannerTuning.DEFAULT.area(1).down() + " -> "
                + ScannerTuning.DEFAULT.area(2).down() + " M, SCAN\u00a0WIDTH "
                + ScannerTuning.DEFAULT.area(1).halfWidth()
                + " -> " + ScannerTuning.DEFAULT.area(2).halfWidth() + " M";
        if (!scanner.equals(depth)) {
            throw failure(helper, "the scanner's gain should read '%s', got '%s'", depth, scanner);
        }
        // The wreck locator reads its reach, as its panel does (WreckTuning.locatorRange).
        String locator = TrackOffer.of(pod(ComponentTrack.LOCATOR, 1, 1), ComponentTrack.LOCATOR)
                .nextLine()
                .orElseThrow()
                .getString();
        String reach = "TIER 2  FINDS WRECKS WITHIN " + WreckTuning.DEFAULT.locatorRange(1) + " -> "
                + WreckTuning.DEFAULT.locatorRange(2) + " M";
        if (!locator.equals(reach)) {
            throw failure(helper, "the locator's gain should read '%s', got '%s'", reach, locator);
        }
        pod.discard();
        helper.succeed();
    }

    /**
     * "DRILL SPEED +43%" for a stat shown as a rise, "TANK 13 -> 17 L" for one shown before and after: the words are
     * the lang file's. The engine's is what the pod lifts, its climb limit to a tenth, as its LOAD gauge and tooltip
     * read it.
     */
    private static String expectedGain(PartAxis axis, PodEntity pod, PodStats before, PodStats after) {
        float from = axis.read(before);
        float to = axis.read(after);
        return switch (axis) {
            case DRILL_TIME -> "DRILL SPEED +" + Math.round((from / to - 1f) * 100f) + "%";
            case ENGINE_POWER -> "LIFT " + lifts(pod, before) + " -> " + lifts(pod, after);
            case HORIZONTAL_SPEED -> "SPEED +" + Math.round((to / from - 1f) * 100f) + "%";
            case MAX_HULL -> "HULL " + Math.round(from) + " -> " + Math.round(to) + " HP";
            case TANK_LITRES -> "TANK " + Math.round(from) + " -> " + Math.round(to) + " L";
            case CARGO_SLOTS -> "CARGO " + Math.round(from) + " -> " + Math.round(to) + " SLOTS";
        };
    }

    private static String lifts(PodEntity pod, PodStats stats) {
        return OreEncumbrance.shown(OreEncumbrance.tenths(PodLoad.of(pod, stats).climbLimit()));
    }

    /** One model of per-tier figures: the spec sheet rates every track and tier with the figure the terminal shows. */
    @GameTest
    public void theSpecSheetAndTheTerminalGiveTheSameFigure(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            List<SpecSheet.Rating> rows =
                    SpecSheets.of(ComponentItems.item(track)).ratings();
            List<UpgradeStat> stats = UpgradeStat.of(track);
            boolean stock = UpgradeTuning.DEFAULT.hasStock(track);
            for (int tier = stock ? 0 : 1; tier <= track.maxTier(); tier++) {
                List<String> sheet = argsOf(rows.get(stock ? tier : tier - 1).value());
                int at = tier;
                List<String> terminal = Stream.concat(stats.stream().limit(1), UpgradeStat.extra(track, tier).stream())
                        .map(stat -> stat.figure(at))
                        .toList();
                if (!sheet.equals(terminal)) {
                    throw failure(
                            helper,
                            "%s at tier %d: the spec sheet rates %s, the terminal %s",
                            track.id(),
                            tier,
                            sheet,
                            terminal);
                }
            }
        }
        helper.succeed();
    }

    /** The tiers the offer sells, lowest first. */
    private static List<Integer> forSale(TrackOffer offer) {
        return offer.rows().stream()
                .filter(TrackOffer.Row::forSale)
                .map(TrackOffer.Row::tier)
                .toList();
    }

    private static List<String> argsOf(Component component) {
        if (!(component.getContents() instanceof TranslatableContents translatable)) {
            throw new AssertionError("not a lang key: " + component);
        }
        return Arrays.stream(translatable.getArgs())
                .map(arg -> arg instanceof Component inner ? inner.getString() : String.valueOf(arg))
                .toList();
    }

    /**
     * Every sold track offers its tier 1 to a pod with no part of it; a fitted or void part is read as the server does.
     */
    @GameTest
    public void tierOneIsOfferedOverAStockPartAndTiersSellInOrder(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            // A navigator's part is not offered to a pod with no navigator seat: the listener has its own test.
            // Nor is a part that works over another, to a pod without it: aMapPartIsLockedUntil... pins that.
            if (track.source() != ComponentTrack.Source.SOLD
                    || track.navigators()
                    || track.needs().isPresent()) {
                continue;
            }
            for (int installed : List.of(0, 1)) {
                // An installed part with no effective tier is another charter's: it counts for nothing.
                TrackOffer offer = TrackOffer.of(pod(track, installed, 0), track);
                if (offer.findSetLocked()
                        || !forSale(offer).equals(List.of(1))
                        || !offer.next().equals(Optional.of(1))) {
                    throw failure(
                            helper,
                            "%s with %d void: tier 1 is the next buy, got %s, %s",
                            track.id(),
                            installed,
                            offer.findSetLocked(),
                            forSale(offer));
                }
            }
        }
        // A fitted scanner on a Mole sells tier 2 alone (#1610), and tier 3 is a row over the cap (#1672).
        TrackOffer fitted = TrackOffer.of(pod(ComponentTrack.SCANNER, 1, 1), ComponentTrack.SCANNER);
        List<TrackOffer.Row.State> states =
                fitted.rows().stream().map(TrackOffer.Row::state).toList();
        if (fitted.findSetLocked()
                || fitted.lockLine().isPresent()
                || !forSale(fitted).equals(List.of(2))
                || !states.equals(List.of(TrackOffer.Row.State.FOR_SALE, TrackOffer.Row.State.OVER_CAP))) {
            throw failure(
                    helper,
                    "a fitted scanner sells tier 2 and shows tier 3 over the cap, got %s, %s, %s, %s",
                    fitted.findSetLocked(),
                    fitted.lockLine(),
                    forSale(fitted),
                    states);
        }
        helper.succeed();
    }

    /**
     * #2550: the hull, the ore's weight, the tank and the slots that the terminal shows are those of the pod parked at
     * it, a chassis' own lean included, at every tier it takes.
     */
    @GameTest
    public void theFiguresAreTheParkedPodsOwn(GameTestHelper helper) {
        Map<UpgradeStat, Function<PodStats, Float>> figures = Map.of(
                UpgradeStat.HULL, PodStats::maxHull,
                UpgradeStat.ORE_WEIGHT, PodStats::oreWeightShare,
                UpgradeStat.TANK, PodStats::tankLitres,
                UpgradeStat.CARGO, stats -> (float) stats.cargoSlots());
        for (Chassis chassis : Chassis.drawn()) {
            PodEntity pod = helper.spawn(PodRegistry.typeOf(chassis), new Vec3(4, 2, 4));
            CharterId owner = CharterId.random();
            PodComponents.register(pod, owner);
            for (ComponentTrack track :
                    List.of(ComponentTrack.HULL, ComponentTrack.CARGO_BAY, ComponentTrack.FUEL_TANK)) {
                for (int tier = 0; tier <= Math.min(track.maxTier(), chassis.tierCap()); tier++) {
                    if (!chassis.takes(track)) {
                        continue;
                    }
                    if (tier > 0) {
                        PodComponents.install(
                                pod, ComponentItems.mint(helper.getLevel().getServer(), track, tier, owner));
                    }
                    for (UpgradeStat stat : UpgradeStat.of(track)) {
                        float real = Objects.requireNonNull(figures.get(stat), stat::name)
                                .apply(PodStats.of(pod));
                        float shown = stat.value(tier).orElseThrow()
                                * ChassisLean.of(chassis.id()).of(stat);
                        if (Math.abs(real - shown) > 0.01f * Math.max(1f, real)) {
                            throw failure(
                                    helper,
                                    "a %s at tier %s has %s %s, the terminal says %s",
                                    chassis.id(),
                                    tier,
                                    stat,
                                    real,
                                    shown);
                        }
                    }
                }
            }
            pod.discard();
        }
        helper.succeed();
    }

    /** #2550: a bare Hauler's engine shows the five tiers it takes, and the one no pod takes once tier 1 is fitted. */
    @GameTest
    public void aBareHaulerShowsNoMoreRowsThanThePanelHolds(GameTestHelper helper) {
        int cap = Chassis.HAULER.tierCap();
        List<List<Integer>> shown = Stream.of(0, 1)
                .map(held -> TrackOffer.of(pod(ComponentTrack.ENGINE, held, held, cap), ComponentTrack.ENGINE))
                .map(offer -> offer.rows().stream().map(TrackOffer.Row::tier).toList())
                .toList();
        if (!shown.equals(List.of(List.of(1, 2, 3, 4, 5), List.of(2, 3, 4, 5, 6)))) {
            throw failure(helper, "a Hauler with no engine part, then with tier 1, shows the tiers %s", shown);
        }
        helper.succeed();
    }

    /** A tier past the cap is priced over the tier below it, which the player holds by the time they can buy it. */
    @GameTest
    public void aTierPastTheCapIsPricedOverTheTierBelowIt(GameTestHelper helper) {
        TrackOffer offer = TrackOffer.of(pod(ComponentTrack.DRILL, 0, 0), ComponentTrack.DRILL);
        TrackOffer.Row over = offer.rows().stream()
                .filter(row -> row.state() == TrackOffer.Row.State.OVER_CAP)
                .findFirst()
                .orElseThrow(() -> failure(helper, "the pod should have a tier past its cap"));
        long expected = UpgradeTuning.DEFAULT.priceOver(ComponentTrack.DRILL, over.tier(), over.tier() - 1);
        if (offer.price(over) != expected) {
            throw failure(helper, "tier %s should cost $%s, got $%s", over.tier(), expected, offer.price(over));
        }
        helper.succeed();
    }

    @GameTest
    public void aFindSetTrackIsLockedAndNamesItsSet(GameTestHelper helper) {
        expectLocked(
                helper,
                TrackOffer.of(pod(ComponentTrack.STRONGBOX, 0, 0), ComponentTrack.STRONGBOX),
                "A LAYER 2 FIND SET GIVES THE COLONY STRONGBOX");
        helper.succeed();
    }

    private static void expectLocked(GameTestHelper helper, TrackOffer offer, String line) {
        String shown = offer.lockLine().map(Component::getString).orElse("<none>");
        if (!offer.findSetLocked() || !shown.equals(line) || !forSale(offer).isEmpty()) {
            throw failure(
                    helper,
                    "%s: expected it locked with '%s' and nothing for sale, got %s with '%s' and %s",
                    offer.track().id(),
                    line,
                    offer.findSetLocked(),
                    shown,
                    forSale(offer));
        }
    }

    @GameTest
    public void theFittedTierIsShown(GameTestHelper helper) {
        expectFitted(helper, ComponentTrack.HULL, 2, 2, "FITTED  TIER 2");
        expectFitted(helper, ComponentTrack.HULL, 4, 2, "FITTED  TIER 4  (WORKS AS TIER 2)");
        expectFitted(helper, ComponentTrack.DRILL, 0, 0, "FITTED  STOCK PART");
        expectFitted(helper, ComponentTrack.LINER, 0, 0, "FITTED  NOTHING");
        expectFitted(helper, ComponentTrack.SCANNER, 1, 0, "FITTED  TIER 1  (VOID)");
        String top = TrackOffer.of(pod(ComponentTrack.BRACE, 1, 1), ComponentTrack.BRACE)
                .nextLine()
                .map(Component::getString)
                .orElse("<none>");
        if (!top.equals("TOP TIER FITTED")) {
            throw failure(helper, "a fitted brace has nothing left to buy, got '%s'", top);
        }
        String capped = TrackOffer.of(pod(ComponentTrack.HULL, 2, 2), ComponentTrack.HULL)
                .nextLine()
                .map(Component::getString)
                .orElse("<none>");
        if (!capped.equals("TIER 2 IS THE BEST THIS CHASSIS WORKS")) {
            throw failure(helper, "a Mole at its cap is told so, got '%s'", capped);
        }
        helper.succeed();
    }

    /**
     * The screen cannot disagree with the server: every row's refusal is {@link TierRefusal#of} for the tier the rules
     * count as held, and every tier the server sells is a row for sale, for every track, part, cap and void part.
     */
    @GameTest
    public void theOfferIsTheServersRule(GameTestHelper helper) {
        for (int cap : List.of(2, 3)) {
            for (ComponentTrack track : ComponentTrack.values()) {
                for (int installed = 0; installed <= track.maxTier(); installed++) {
                    for (int effective : List.of(0, Math.min(installed, cap))) {
                        TrackOffer offer = TrackOffer.of(pod(track, installed, effective, cap), track);
                        if (!offer.takes()) {
                            // A part the pod cannot take (the listener on a pod with no navigator seat) is refused
                            // before the tier rules: thePassiveListenerIsSoldAtTierOne... pins that offer.
                            continue;
                        }
                        int held = effective > 0 ? installed : 0;
                        for (TrackOffer.Row row : offer.rows()) {
                            if (!row.refusal()
                                    .equals(TierRefusal.of(
                                            track,
                                            row.tier(),
                                            held,
                                            cap,
                                            track.needs().isEmpty()))) {
                                throw failure(
                                        helper,
                                        "%s at %d/%d cap %d: row %s",
                                        track.id(),
                                        installed,
                                        effective,
                                        cap,
                                        row);
                            }
                        }
                        for (int tier = 1; tier <= track.maxTier(); tier++) {
                            boolean sold = TierRefusal.of(
                                            track,
                                            tier,
                                            held,
                                            cap,
                                            track.needs().isEmpty())
                                    .isEmpty();
                            if (sold != forSale(offer).contains(tier)) {
                                throw failure(
                                        helper,
                                        "%s at %d/%d cap %d: the server %s tier %d, the offer %s",
                                        track.id(),
                                        installed,
                                        effective,
                                        cap,
                                        sold ? "sells" : "refuses",
                                        tier,
                                        forSale(offer));
                            }
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    /** #2264: the view from above is a locked row that names Map memory, and for sale once a pod works that. */
    @GameTest
    public void aMapPartIsLockedUntilThePartItWorksOverIsFitted(GameTestHelper helper) {
        TrackOffer bare = TrackOffer.of(pod(ComponentTrack.MAP_MEMORY, 0, 0), ComponentTrack.MAP_ABOVE);
        TrackOffer dead = TrackOffer.of(pod(ComponentTrack.MAP_MEMORY, 1, 0), ComponentTrack.MAP_ABOVE);
        TrackOffer over = TrackOffer.of(pod(ComponentTrack.MAP_MEMORY, 1, 1), ComponentTrack.MAP_ABOVE);
        for (TrackOffer locked : List.of(bare, dead)) {
            if (!locked.rows().stream()
                    .map(TrackOffer.Row::state)
                    .toList()
                    .equals(List.of(TrackOffer.Row.State.NEEDS_PART))) {
                throw failure(helper, "without Map memory the view from above is locked by it, got %s", locked.rows());
            }
        }
        String named = TierRefusal.needed(ComponentTrack.MAP_ABOVE).getString();
        if (!named.equals("MAP MEMORY") || !forSale(over).equals(List.of(1))) {
            throw failure(helper, "the lock names '%s', and over Map memory it sells %s", named, forSale(over));
        }
        helper.succeed();
    }

    private static void expectFitted(
            GameTestHelper helper, ComponentTrack track, int installed, int effective, String line) {
        String shown = TrackOffer.of(pod(track, installed, effective), track)
                .fittedLine()
                .getString();
        if (!shown.equals(line)) {
            throw failure(
                    helper,
                    "%s at tier %d (works as %d) should read '%s', got '%s'",
                    track.id().toUpperCase(Locale.ROOT),
                    installed,
                    effective,
                    line,
                    shown);
        }
    }

    /**
     * #1028: the passive listener's one tier is a row for sale, not a lock, and its line reads how far
     * it hears in metres. On a pod with no navigator seat (a Mole) the track offers nothing and says why.
     */
    @GameTest
    public void thePassiveListenerIsSoldAtTierOneToAPodWithANavigatorSeat(GameTestHelper helper) {
        List<UpgradeView.Slot> slots = Arrays.stream(ComponentTrack.values())
                .map(each -> new UpgradeView.Slot(each, 0, 0))
                .toList();
        TrackOffer prospector = TrackOffer.of(
                new UpgradeView.Pod(
                        "PROSPECTOR-0001", Chassis.PROSPECTOR.id(), Chassis.PROSPECTOR.tierCap(), false, true, slots),
                ComponentTrack.LISTENER);
        if (prospector.findSetLocked()
                || prospector.rows().size() != 1
                || prospector.rows().getFirst().tier() != 1
                || !prospector.rows().getFirst().forSale()) {
            throw failure(helper, "a Prospector is offered tier 1 of the listener for sale, got %s", prospector.rows());
        }
        String line = prospector.nextLine().orElseThrow().getString();
        String expected = "TIER 1  HEARS FAST MOVERS WITHIN " + ListeningTuning.DEFAULT.rangeBlocks() + " M";
        if (!line.equals(expected)) {
            throw failure(helper, "the listener's line should read '%s', got '%s'", expected, line);
        }
        TrackOffer mole = TrackOffer.of(
                new UpgradeView.Pod("MOLE-0001", Chassis.MOLE.id(), Chassis.MOLE.tierCap(), false, false, slots),
                ComponentTrack.LISTENER);
        if (mole.takes() || !mole.rows().isEmpty() || mole.lockLine().isPresent()) {
            throw failure(helper, "a Mole takes no listener, got rows %s", mole.rows());
        }
        String why = mole.nextLine().orElseThrow().getString();
        if (!why.equals(Component.translatable("screen.deepcharter.upgrade.no_navigator_seat")
                .getString())) {
            throw failure(helper, "a Mole's listener should say it needs a navigator seat, got '%s'", why);
        }
        if (Chassis.MOLE.takes(ComponentTrack.LISTENER)
                || !Chassis.PROSPECTOR.takes(ComponentTrack.LISTENER)
                || Chassis.TUG.takes(ComponentTrack.LISTENER)) {
            throw failure(helper, "only a chassis with a navigator seat takes the listener");
        }
        helper.succeed();
    }

    /**
     * A Mole's view with {@code track} at {@code installed}, working at {@code effective}, and nothing on the other
     * tracks.
     */
    private static UpgradeView.Pod pod(ComponentTrack track, int installed, int effective) {
        return pod(track, installed, effective, MOLE_CAP);
    }

    private static UpgradeView.Pod pod(ComponentTrack track, int installed, int effective, int cap) {
        List<UpgradeView.Slot> slots = Arrays.stream(ComponentTrack.values())
                .map(each -> each == track
                        ? new UpgradeView.Slot(each, installed, effective)
                        : new UpgradeView.Slot(each, 0, 0))
                .toList();
        // A pod with a Prospector's cap has its navigator seat, so the listener's rules are walked there too.
        return new UpgradeView.Pod(
                "MOLE-0001", Chassis.MOLE.id(), cap, false, cap >= Chassis.PROSPECTOR.tierCap(), slots);
    }
}
