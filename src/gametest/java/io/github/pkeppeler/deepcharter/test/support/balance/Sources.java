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

    /** Why the ways to get what sells do not fit the model; empty when they do. */
    public static List<String> problems(Map<Gain.Ware, Set<String>> sources) {
        List<String> problems = new ArrayList<>();
        Map<EconomyEntry, Rule> rules = new LinkedHashMap<>();
        Economy.entries().forEach(entry -> rules.put(entry, Rules.of(entry)));
        List<LeftOut.Item> items = new ArrayList<>(LeftOut.of(rules));
        sources.forEach((ware, places) -> places.forEach(source -> {
            Rule rule = of(ware, source);
            if (rule instanceof Rule.Aside aside) {
                items.add(LeftOut.Item.found(ware, source, aside));
            } else if (rule instanceof Rule.Even even) {
                LeftOut.uneven(ware.id() + " from " + source, ware.dollars(), even)
                        .ifPresent(problems::add);
            } else if (rule == null) {
                problems.add(ware.id() + " sells for $" + ware.dollars() + " and comes from " + source
                        + ", which the balance model does not know." + FIX);
            }
        }));
        problems.addAll(LeftOut.problems(items, Limits.read()));
        return problems;
    }

    private static @Nullable Rule of(Gain.Ware ware, String source) {
        if (source.startsWith(FILL)) {
            return dug(ware, source.substring(FILL.length())) ? new Rule.Counted() : null;
        }
        return switch (source) {
            case FEATURE + "deepcharter:claim_cave_ores" -> onWalls(ware) ? new Rule.Counted() : null;
            // Each wreck bay has one locker, and the Badger's shrine one block. The restore takes the catalyst.
            case "the loot table deepcharter:chests/wreck_locker" -> lyingAtTheWreck(2, Chassis.PROSPECTOR, ware);
            case FEATURE + "deepcharter:badger_shrine" -> lyingAtTheWreck(3, Chassis.BADGER, ware);
            // Bought for more than it sells for.
            case "the catalyst shop" ->
                new Rule.Even(Entries.of(ware.id().getPath().replace("ore/", "catalyst/")), 1);
            default -> null;
        };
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
    private static Rule lyingAtTheWreck(int layer, Chassis chassis, Gain.Ware ware) {
        return HangarTuning.DEFAULT
                .restoreCost(chassis)
                .catalyst()
                .filter(catalyst -> catalyst.ore().sale() == ware)
                .<Rule>map(catalyst -> new Rule.Even(ware, catalyst.count()))
                .orElseGet(() -> new Rule.Aside(layer, 1));
    }
}
