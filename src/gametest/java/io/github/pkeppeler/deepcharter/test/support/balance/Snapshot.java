package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pad.PadTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the progression model says of the game as it is, as the lines of {@code balance/snapshot.txt}: one fact a line,
 * in a fixed order, rounded, so that a change to the balance reads as a sentence in a diff. A new ore, find, message,
 * order, item, part or chassis is in it without a change here.
 */
public final class Snapshot {
    /** (A) A judgment is worth measuring when a third off moves the climb by this share. */
    private static final double WORTH_MEASURING = 0.125;

    static final int CREW = 4;
    /** Where a climb is measured: what ends a stage of it. */
    private static final List<String> MARKS = List.of("engine 2", "prospector restore", "badger restore", "engine 4");

    /** What has a line so far. */
    private final Set<EconomyEntry> said = new HashSet<>();

    private final Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING);
    private final Climb quick = ProgressionModel.climb(1, Pilot.QUICK, Shopper.EVERYTHING);
    private final Climb slow = ProgressionModel.climb(1, Pilot.SLOW, Shopper.EVERYTHING);
    private final Climb straight = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN);
    private final Climb crew = ProgressionModel.climb(CREW, Pilot.TYPICAL, Shopper.EVERYTHING);
    private final Climb crewStraight = ProgressionModel.climb(CREW, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN);

    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        for (OreType ore : OreType.values()) {
            lines.add("ore %s: sells for %s, weighs %.0f"
                    .formatted(ore.itemId().getPath(), price(ore.sale()), ore.mass()));
        }
        for (FindKind find : FindKind.values()) {
            lines.add("find %s: sells for %s, weighs %.0f".formatted(find.id(), price(find.sale()), find.mass()));
        }
        parts(lines);
        chances(lines);
        income(lines);
        prices(lines);
        dives(lines);
        upgrades(lines);
        pace(lines);
        lines.addAll(new Report(new Questions(ProgressionModel.WhatIf.AS_IT_IS)).lines());
        assumptions(lines);
        others(lines);
        return lines;
    }

    /**
     * What each part does, from the stock part to the last tier. Where the number is only the tier's, what the tier
     * does is in the track's own tuning and not here (#2315).
     */
    private static void parts(List<String> lines) {
        for (ComponentTrack track : ComponentTrack.values()) {
            List<String> values = new ArrayList<>();
            for (int tier = 0; tier <= track.maxTier(); tier++) {
                values.add(new BigDecimal(Float.toString(UpgradeTuning.DEFAULT.value(track, tier)))
                        .stripTrailingZeros()
                        .toPlainString());
            }
            lines.add("part %s: %s from stock to tier %d"
                    .formatted(track.id(), String.join(", ", values), track.maxTier()));
        }
    }

    /** The chance of each sale ore and find for one block of a zone's rock, in percent, as its fill has it. */
    private static void chances(List<String> lines) {
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            for (String zone : EarlyRunModel.zoneNames(layer)) {
                List<String> chances = new ArrayList<>();
                for (OreType ore : OreType.values()) {
                    chance(chances, zone, ore.blockId().toString(), ore.itemId().getPath());
                }
                for (FindKind find : FindKind.values()) {
                    chance(chances, zone, find.blockId().toString(), find.id());
                }
                lines.add("rock %s: %s".formatted(zone, String.join(", ", chances)));
            }
        }
    }

    private static void chance(List<String> chances, String zone, String block, String name) {
        double chance = EarlyRunModel.placedChance(zone, block);
        if (chance > 0) {
            String percent = BigDecimal.valueOf(chance)
                    .movePointRight(2)
                    .stripTrailingZeros()
                    .toPlainString();
            chances.add(name + " " + percent + "%");
        }
    }

    private void income(List<String> lines) {
        OutpostTuning outpost = OutpostTuning.DEFAULT;
        lines.add("income outpost: pays %d%% of the colony's price".formatted(outpost.sellPercent()));
        for (Transmission message : TransmissionCatalog.all()) {
            message.bonus()
                    .ifPresent(bonus -> lines.add("income message %s: %s once"
                            .formatted(
                                    message.id().getPath(), price(Entries.of("bonus/" + bonus.getSerializedName())))));
        }
        for (WorkOrder order : WorkOrder.values()) {
            lines.add("income order %s: %s for %d %s, %s"
                    .formatted(
                            order.id().getPath(),
                            price(Entries.of("order/" + order.getSerializedName())),
                            order.quantity(),
                            order.ore().itemId().getPath(),
                            order.repeatable() ? "again and again" : "once"));
        }
        lines.add("income tow job: %s once".formatted(price(Entries.of("tow_job"))));
        lines.add("income vault payroll: %s once".formatted(price(Entries.of("vault_payroll"))));
    }

    private void prices(List<String> lines) {
        lines.add("price fuel: %s a litre, %s at an outpost"
                .formatted(
                        price(Entries.of("fuel/litre")),
                        dollars(Entries.of("fuel/litre").dollars() * OutpostTuning.DEFAULT.fuelPriceFactor())));
        lines.add("price coolant canister: " + price(Entries.of("fuel/coolant_canister")));
        lines.add("price hull repair: %s a point".formatted(price(Entries.of("repair/hull_point"))));
        lines.add("price soot service: %s a litre".formatted(price(Entries.of("fuel/soot_litre"))));
        lines.add("price new mole: from " + price(Entries.of("hangar/new_mole")));
        lines.add("price mole restore: " + price(Entries.of("restore/mole")));
        lines.add("price own pod restore: from " + price(Entries.of("hangar/restore")));
        lines.add("price rescue tug: " + price(Entries.of("hangar/tug")));
        lines.add("price recovery fee: " + price(Entries.of("recovery/fee")));
        lines.add("price repaint: " + price(Entries.of("hangar/repaint")));
        lines.add("price write-off: from %s of debt".formatted(price(Entries.of("hangar/write_off"))));
        for (OreType ore : OreType.values()) {
            HangarTuning.DEFAULT.catalysts().stream()
                    .filter(catalyst -> catalyst.ore() == ore)
                    .forEach(catalyst -> lines.add("price catalyst %s: %s"
                            .formatted(
                                    ore.itemId().getPath(),
                                    price(Entries.of("catalyst/" + ore.itemId().getPath())))));
        }
        lines.add("price pad plate: " + price(Entries.of("pad/plate")));
        lines.add("price pad trip: %s for each unit of mass and each %d blocks of depth"
                .formatted(price(Entries.of("pad/trip")), PadTuning.DEFAULT.depthStep()));
        for (Building building : Building.values()) {
            lines.add("price fuse %s: %s".formatted(building.id(), price(Entries.of("fuse/" + building.id()))));
        }
        for (Consumable item : Consumable.values()) {
            lines.add("price %s: %s%s"
                    .formatted(
                            item.itemId().getPath(),
                            price(Entries.of("item/" + item.itemId().getPath())),
                            item.perPurchase() > 1 ? " for " + item.perPurchase() : ""));
        }
    }

    /** What the lines above have no words for: a new price is in the snapshot whether or not anyone thinks of it. */
    private void others(List<String> lines) {
        for (EconomyEntry entry : Economy.entries()) {
            // A restore's ore is worth what its own line says it sells for.
            boolean paidInOre = entry.id().getPath().matches("restore/\\w+_ore");
            if (!paidInOre && !said.contains(entry)) {
                lines.add("price %s: %s".formatted(entry.id().getPath(), price(entry)));
            }
        }
    }

    /** A dive into each zone, from its top, in the layer's pod with the best main parts it takes. */
    private static void dives(List<String> lines) {
        for (Map.Entry<String, Dive> entry : Dives.byZone().entrySet()) {
            Dive dive = entry.getValue();
            lines.add(
                    "dive %s: %.1f minutes, %.0f ores for %s, %s spent, home on %s, %.0f in 100 cut short and %.1f wrecked"
                            .formatted(
                                    entry.getKey(),
                                    dive.seconds() / 60,
                                    dive.ores(),
                                    dollars(coarse(dive.gross())),
                                    dollars(coarse(dive.costs())),
                                    dive.end().words(),
                                    dive.cutShort() * 100,
                                    dive.wreck() * 100));
        }
    }

    private void upgrades(List<String> lines) {
        for (Buy buy : Buy.all()) {
            String line = "upgrade %s: %s, ".formatted(buy.id(), price(buy.entry()));
            if (buy.isExtra()) {
                lines.add(line + "an extra, bought once nothing else is left");
                continue;
            }
            Optional<Double> typical = solo.first(buy.id());
            if (typical.isEmpty()) {
                lines.add(line + "no built pod takes it");
                continue;
            }
            line += "solo %s min (%s to %s)"
                    .formatted(
                            minutes(typical.get()),
                            minutes(quick.first(buy.id()).orElseThrow()),
                            minutes(slow.first(buy.id()).orElseThrow()));
            line += straight.first(buy.id())
                    .map(at -> ", straight down " + minutes(at))
                    .orElse("");
            line += ", crew of %d first %s, all %s"
                    .formatted(
                            CREW,
                            minutes(crew.first(buy.id()).orElseThrow()),
                            minutes(crew.all(buy.id()).orElseThrow()));
            line += crewStraight
                    .first(buy.id())
                    .map(at -> ", straight down " + minutes(at))
                    .orElse("");
            lines.add(line);
        }
    }

    private void pace(List<String> lines) {
        lines.add(
                "pace solo: they leave layer 1 after %d dives with %d upgrades, at most %d in a row with nothing bought"
                        .formatted(
                                solo.moleDives(0).size(),
                                solo.moleDives(0).stream()
                                        .mapToInt(dive -> dive.bought().size())
                                        .sum(),
                                solo.longestWait()));
        List<String> finished = new ArrayList<>();
        for (int pilot = 0; pilot < CREW; pilot++) {
            finished.add(minutes(crew.moleFinished(pilot)));
        }
        lines.add("pace crew of %d: their Moles are finished at %s min".formatted(CREW, String.join(", ", finished)));
    }

    /**
     * Each judgment of the model, and whether the climb hangs on it enough to be worth measuring in play. How much is
     * left out: a purchase that falls on another landing can move it as much.
     */
    private void assumptions(List<String> lines) {
        for (Assumption assumption : Assumption.values()) {
            double most = 0;
            for (double factor : new double[] {2 / 3.0, 4 / 3.0}) {
                Climb moved = ProgressionModel.climb(1, Pilot.TYPICAL.with(assumption, factor), Shopper.EVERYTHING);
                for (String mark : MARKS) {
                    double before = solo.first(mark).orElseThrow();
                    most = Math.max(most, Math.abs(moved.first(mark).orElseThrow() / before - 1));
                }
            }
            if (assumption == Assumption.READY_SHARES) {
                most = Math.max(most, withoutSharing());
            }
            lines.add("assumption %s: %s%s"
                    .formatted(
                            assumption.name().toLowerCase(Locale.ROOT),
                            BigDecimal.valueOf(assumption.value())
                                    .stripTrailingZeros()
                                    .toPlainString(),
                            most >= WORTH_MEASURING ? ", worth measuring" : ""));
        }
    }

    /**
     * How much longer a crew waits for its last pod before the last layer when a ready pod shares nothing: a yes or no
     * that a third more or less does not change, and that one player alone never meets.
     */
    private double withoutSharing() {
        Climb selfish = ProgressionModel.climb(CREW, Pilot.TYPICAL.sharingNothing(), Shopper.EVERYTHING);
        return waitForTheLast(selfish) / waitForTheLast(crew) - 1;
    }

    private static double waitForTheLast(Climb climb) {
        int layer = CampaignBands.lastLayer();
        return climb.readyFor(layer, CREW - 1).orElseThrow()
                - climb.readyFor(layer, 0).orElseThrow();
    }

    /** The minutes, as the snapshot rounds them, at which the first pilot of {@code climb} buys each thing. */
    public static Map<String, Integer> figures(Climb climb) {
        Map<String, Integer> minutes = new LinkedHashMap<>();
        for (Buy buy : Buy.all()) {
            climb.first(buy.id()).ifPresent(at -> minutes.put(buy.id(), rounded(at)));
        }
        return minutes;
    }

    private static String minutes(double at) {
        return Integer.toString(rounded(at));
    }

    /**
     * Minutes to about a twentieth: a step finer than the model is right to would only make two changes that are each
     * small touch the same lines.
     */
    static int rounded(double minutes) {
        int step = minutes < 15 ? 1 : minutes < 60 ? 2 : minutes < 180 ? 5 : 10;
        return (int) Math.round(minutes / step) * step;
    }

    /** Dollars to two figures. */
    static long coarse(double dollars) {
        long step = 1;
        while (dollars / step >= 100) {
            step *= 10;
        }
        return Math.round(dollars / step) * step;
    }

    private String price(EconomyEntry entry) {
        said.add(entry);
        return dollars(entry.dollars());
    }

    private static String dollars(long amount) {
        return String.format(Locale.ROOT, "$%,d", amount);
    }
}
