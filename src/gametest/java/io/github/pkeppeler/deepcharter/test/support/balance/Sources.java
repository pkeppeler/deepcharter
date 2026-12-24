package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/**
 * The model's place for every way the world gives something that sells (ADR 0229). A new vein, chest, drop or recipe
 * raises income with no new price, so {@code ObtainableItemsTest}, which walks every source of every item, hands each
 * pair here. A pair is in the zones the model digs, or found once and small, or it fails.
 */
public final class Sources {
    /** Before the id of a placed feature, in the name of a source. */
    public static final String FEATURE = "the feature ";

    private static final String FILL = FEATURE + "deepcharter:fill_";
    private static final String FIX =
            " Edit src/gametest/java/io/github/pkeppeler/deepcharter/test/support/balance/Sources.java"
                    + " (and what the model digs, in ZoneOre), then run tools/gametest.sh 'obtainable_items_test*'.";

    private Sources() {}

    /** What sells and is in no place that the walk found: it is no item that the walk knows as something that sells. */
    public static List<String> unseen(Set<Gain.Ware> found) {
        return Economy.entries().stream()
                .filter(entry -> entry instanceof Gain.Ware ware && !found.contains(ware))
                .map(entry ->
                        entry.id() + " sells for $" + entry.dollars() + " and the walk over every source of every item"
                                + " meets none: teach Derivation.obtain in ObtainableItemsTest which item it is, or give it a"
                                + " source.")
                .toList();
    }

    /**
     * Why the ways to get what sells do not fit the model; empty when they do.
     *
     * @param sources for each thing that sells, its sources and the most of it that one gives at once
     */
    public static List<String> problems(Map<Gain.Ware, Map<String, Integer>> sources) {
        List<String> problems = new ArrayList<>();
        Map<EconomyEntry, Rule> rules = new LinkedHashMap<>();
        Economy.entries().forEach(entry -> rules.put(entry, Rules.of(entry)));
        List<LeftOut.Item> items = new ArrayList<>(LeftOut.of(rules));
        sources.forEach((ware, places) -> places.forEach((source, most) -> {
            String what = ware.id() + " from " + source;
            switch (of(ware, source, most)) {
                case null ->
                    problems.add(ware.id() + " sells for $" + ware.dollars() + " and comes from " + source
                            + ", which the balance model does not know." + FIX);
                case Rule.Aside aside -> items.add(LeftOut.Item.found(ware, source, aside));
                case Rule.Even even ->
                    LeftOut.uneven(what, ware.dollars() * most, even).ifPresent(problems::add);
                case Rule.Counted counted
                when most > 1 ->
                    problems.add(what + " comes " + most + " at a time, and the balance model digs one a block." + FIX);
                case Rule.Counted counted -> {
                    // The model digs it.
                }
                case Rule.OutOfReach out -> throw new IllegalStateException(what + " is no purchase");
                case Rule.Loss loss -> throw new IllegalStateException(what + " is no loss");
            }
        }));
        problems.addAll(LeftOut.problems(items, Limits.read()));
        return problems;
    }

    private static @Nullable Rule of(Gain.Ware ware, String source, int most) {
        if (source.startsWith(FILL)) {
            return dug(ware, source.substring(FILL.length())) ? new Rule.Counted() : null;
        }
        return switch (source) {
            case FEATURE + "deepcharter:claim_cave_ores" -> onWalls(ware) ? new Rule.Counted() : null;
            // Each wreck bay has one locker, and the Badger's shrine one block. The restore takes the catalyst.
            case "the loot table deepcharter:chests/wreck_locker" -> lyingAtTheWreck(2, Chassis.PROSPECTOR, ware, most);
            case FEATURE + "deepcharter:badger_shrine" -> lyingAtTheWreck(3, Chassis.BADGER, ware, most);
            // Bought for more than it sells for.
            case "the catalyst shop" -> evenPurchase(ware);
            default -> null;
        };
    }

    /** The rule of a catalyst found at the wreck of a {@code chassis}. Throws for anything its restore leaves. */
    public static Rule evenRestore(Chassis chassis, EconomyEntry found) {
        return Rule.Even.restoring(chassis, found);
    }

    /** The rule of an ore bought at the catalyst shop. Throws for anything it does not sell. */
    public static Rule evenPurchase(EconomyEntry ore) {
        return Rule.Even.bought(ore);
    }

    private static boolean dug(Gain.Ware ware, String zone) {
        return IntStream.rangeClosed(1, CampaignBands.lastLayer())
                        .anyMatch(layer -> EarlyRunModel.zoneNames(layer).contains(zone))
                && load(zone).inRock().stream().anyMatch(each -> each.sale() == ware);
    }

    /** True when the survey of layer 1's cave walls met it. */
    private static boolean onWalls(Gain.Ware ware) {
        return EarlyRunModel.zoneNames(1).stream()
                .flatMap(zone -> load(zone).onWalls().stream())
                .anyMatch(each -> each.sale() == ware);
    }

    private static ZoneOre load(String zone) {
        return ZoneOre.load(zone, BalanceFiles.read(BalanceFiles.CAVE_ORE), Prices.AS_THEY_ARE);
    }

    /** What lies at a wreck in {@code layer}: its restore takes the catalyst, and the rest can be sold. */
    private static Rule lyingAtTheWreck(int layer, Chassis chassis, Gain.Ware ware, int most) {
        return HangarTuning.DEFAULT
                .restoreCost(chassis)
                .catalyst()
                .filter(catalyst -> catalyst.ore().sale() == ware)
                .<Rule>map(catalyst -> evenRestore(chassis, ware))
                .orElseGet(() -> new Rule.Aside(layer, most));
    }
}
