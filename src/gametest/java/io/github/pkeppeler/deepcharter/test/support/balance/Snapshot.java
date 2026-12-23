package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the progression model says of the game as it is, as the lines of {@code balance/snapshot.txt}: one fact a line,
 * in a fixed order, rounded, so that a change to the balance reads as a sentence in a diff. A new ore, find, message,
 * order, item, part or chassis is in it without a change here.
 */
public final class Snapshot {
    private static final int CREW = 4;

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
                    .formatted(ore.itemId().getPath(), dollars(ore.value()), ore.mass()));
        }
        for (FindKind find : FindKind.values()) {
            lines.add("find %s: sells for %s, weighs %.0f".formatted(find.id(), dollars(find.value()), find.mass()));
        }
        income(lines);
        prices(lines);
        dives(lines);
        upgrades(lines);
        return lines;
    }

    private static void income(List<String> lines) {
        OutpostTuning outpost = OutpostTuning.DEFAULT;
        lines.add("income outpost: pays %d%% of the colony's price".formatted(outpost.sellPercent()));
        for (Transmission message : TransmissionCatalog.all()) {
            message.bonus()
                    .ifPresent(bonus -> lines.add(
                            "income message %s: %s once".formatted(message.id().getPath(), dollars(bonus.amount()))));
        }
        for (WorkOrder order : WorkOrder.values()) {
            lines.add("income order %s: %s for %d %s, %s"
                    .formatted(
                            order.id().getPath(),
                            dollars(order.reward()),
                            order.quantity(),
                            order.ore().itemId().getPath(),
                            order.repeatable() ? "again and again" : "once"));
        }
        lines.add("income vault payroll: %s once".formatted(dollars(FindSetTuning.DEFAULT.vaultPayroll())));
    }

    private static void prices(List<String> lines) {
        HangarTuning hangar = HangarTuning.DEFAULT;
        long litre = FuelTuning.DEFAULT.pricePerLitre();
        lines.add("price fuel: %s a litre, %s at an outpost"
                .formatted(dollars(litre), dollars(litre * OutpostTuning.DEFAULT.fuelPriceFactor())));
        lines.add("price coolant canister: "
                + dollars(CoolantPump.price(PodCoolantTuning.DEFAULT.quenchesPerCanister())));
        lines.add("price hull repair: %s a point".formatted(dollars(RepairTuning.DEFAULT.repairCostPerHp())));
        lines.add("price soot service: %s a litre"
                .formatted(dollars(FuelTuning.DEFAULT.soot().servicePerLitre())));
        lines.add("price new mole: " + dollars(hangar.newMolePrice()));
        lines.add("price mole restore: "
                + dollars(hangar.restoreCost(Chassis.MOLE).money()));
        lines.add("price rescue tug: " + dollars(hangar.tugPrice()));
        lines.add("price repaint: " + dollars(hangar.repaintPrice()));
        lines.add("price write-off: %s of debt".formatted(dollars(hangar.writeOffCost())));
        for (OreType ore : OreType.values()) {
            hangar.catalysts().stream()
                    .filter(catalyst -> catalyst.ore() == ore)
                    .forEach(catalyst -> lines.add(
                            "price catalyst %s: %s".formatted(ore.itemId().getPath(), dollars(catalyst.price()))));
        }
        for (Consumable item : Consumable.values()) {
            lines.add("price %s: %s%s"
                    .formatted(
                            item.itemId().getPath(),
                            dollars(item.price()),
                            item.perPurchase() > 1 ? " for " + item.perPurchase() : ""));
        }
    }

    /** A dive into each zone, from its top, in the layer's pod with the best parts it takes. */
    private static void dives(List<String> lines) {
        for (Map.Entry<String, Dive> entry : zoneDives().entrySet()) {
            Dive dive = entry.getValue();
            lines.add("dive %s: %.1f minutes, %.0f ores for %s, %s spent, home on %s"
                    .formatted(
                            entry.getKey(),
                            dive.seconds() / 60,
                            dive.ores(),
                            dollars(coarse(dive.gross())),
                            dollars(coarse(dive.costs())),
                            dive.end().words()));
        }
    }

    /** The typical pilot's dive into each built zone, by the zone's name. */
    public static Map<String, Dive> zoneDives() {
        Map<String, Dive> dives = new LinkedHashMap<>();
        List<String> survey = BalanceFiles.read(BalanceFiles.CAVE_ORE);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            Chassis chassis = CaveSurvey.podOf(layer);
            Map<ComponentTrack, Integer> best = new EnumMap<>(ComponentTrack.class);
            Buy.CORE.forEach(track -> best.put(track, Math.min(track.maxTier(), chassis.tierCap())));
            List<String> zones = EarlyRunModel.zoneNames(layer);
            double rows = CampaignBands.layer(layer).height() / (double) zones.size();
            for (int index = 0; index < zones.size(); index++) {
                dives.put(
                        zones.get(index),
                        Dive.run(
                                Pilot.TYPICAL,
                                chassis,
                                ProgressionModel.stats(best),
                                layer,
                                ZoneOre.load(zones.get(index), survey),
                                index * rows,
                                rows,
                                0));
            }
        }
        return dives;
    }

    private void upgrades(List<String> lines) {
        for (Buy buy : Buy.all()) {
            String line = "upgrade %s: %s, ".formatted(buy.id(), dollars(buy.price()));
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

    /** The minutes, as the snapshot rounds them, at which the typical solo pilot buys each thing: what targets hold. */
    public Map<String, Integer> soloMinutes() {
        Map<String, Integer> minutes = new LinkedHashMap<>();
        for (Buy buy : Buy.all()) {
            solo.first(buy.id()).ifPresent(at -> minutes.put(buy.id(), rounded(at)));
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

    private static String dollars(long amount) {
        return String.format(Locale.ROOT, "$%,d", amount);
    }
}
