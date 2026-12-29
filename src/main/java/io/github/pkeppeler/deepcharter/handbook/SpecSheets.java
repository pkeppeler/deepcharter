package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItem;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeStat;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Builds the spec sheet of an item from the numbers the game itself runs on: the part tiers of {@link UpgradeTuning} and the tunings
 * of the parts, the shop's {@link Consumable} prices and {@link RepairTuning}, the ores' {@link OreType} values, and the item's own stack
 * size and durability. There is no table of ratings to drift: a changed tuning changes the sheet.
 *
 * <p>Every Company item has a sheet with its own blurb ({@code deepcharter.spec.<path>}); any other item has a sheet that says
 * it is stock, with what it shares with all items. All text is lang keys under {@code deepcharter.spec}. The same code runs on the
 * client, which reads the tunings, the registries and the synced item tags the same way, so nothing but the lang is sent.
 */
public final class SpecSheets {
    private static final String KEY = "deepcharter.spec.";

    private SpecSheets() {}

    /** Whether {@code item} is Company issue: registered by this mod. */
    public static boolean isCompany(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(DeepCharter.MOD_ID);
    }

    /** The sheet of {@code item}. */
    public static SpecSheet of(Item item) {
        Identifier id = BuiltInRegistries.ITEM.getKey(item);
        boolean company = isCompany(item);
        List<SpecSheet.Rating> ratings = new ArrayList<>();
        if (company) {
            company(item, id, ratings);
        }
        shared(item, ratings);
        return new SpecSheet(
                item,
                Component.translatable(KEY + (company ? "kind.company" : "kind.stock")),
                Component.translatable(
                        KEY + (company ? "item." + id.getPath() : "stock"),
                        Consumable.byItemId(id).map(Consumable::lineArgs).orElseGet(() -> new Object[0])),
                ratings);
    }

    private static void company(Item item, Identifier id, List<SpecSheet.Rating> ratings) {
        if (item instanceof ComponentItem part) {
            partTiers(part.track(), 0, ratings);
            ratings.add(rating("fit", "use_on_pod"));
            return;
        }
        Optional<ComponentTrack> unit = PartUnits.trackOf(new ItemStack(item));
        if (unit.isPresent()) {
            partTiers(unit.get(), 1, ratings);
            return;
        }
        Optional<Consumable> consumable = Consumable.byItemId(id);
        if (consumable.isPresent()) {
            consumable(consumable.get(), ratings);
            return;
        }
        for (OreType ore : OreType.values()) {
            if (ore.itemId().equals(id) || ore.blockId().equals(id)) {
                ratings.add(dollars("worth", OutpostRates.colonyOrePrice(ore)));
            }
        }
        if (id.getPath().equals("reserve_tank")) {
            ratings.add(rating("tank", "litres", number(FuelTuning.DEFAULT.reserveLitres())));
        }
    }

    /** What every item has: its stack size, its durability when it wears, and whether a pod burns it. */
    private static void shared(Item item, List<SpecSheet.Rating> ratings) {
        ItemStack stack = new ItemStack(item);
        if (stack.is(PodFuelItems.TAG)) {
            ratings.add(rating("pod_fuel", "yes"));
        }
        ratings.add(rating("stack", "count", stack.getMaxStackSize()));
        if (stack.isDamageableItem()) {
            ratings.add(rating("durability", "count", stack.getMaxDamage()));
        }
    }

    /** One row for each tier of {@code track} from {@code first}: the tier and its price, then the track's figure at that tier. */
    private static void partTiers(ComponentTrack track, int first, List<SpecSheet.Rating> ratings) {
        UpgradeTuning tuning = UpgradeTuning.DEFAULT;
        int top = first == 1 ? 1 : track.maxTier();
        for (int tier = first; tier <= top; tier++) {
            if (tier == 0 && !tuning.hasStock(track)) {
                continue;
            }
            Component label = tier == 0 ? Component.translatable(KEY + "tier.stock") : tierLabel(track, tier);
            ratings.add(new SpecSheet.Rating(label, tierFigure(track, tier)));
        }
    }

    /** A part tier's label: a find set's (#1878), or bought at its price. */
    private static Component tierLabel(ComponentTrack track, int tier) {
        return switch (track.source()) {
            case FIND_SET -> Component.translatable(KEY + "tier.reward", tier);
            case SOLD ->
                Component.translatable(KEY + "tier.bought", tier, Money.format(UpgradePrices.listed(track, tier)));
        };
    }

    /**
     * The figure a track is rated for at {@code tier}: its first {@link UpgradeStat}, the one model of per-tier figures
     * the upgrade terminal reads too, so the sheet and the terminal cannot disagree, with the
     * {@link UpgradeStat#extra} of a tier that has one. The spoil hopper has no figure.
     */
    private static Component tierFigure(ComponentTrack track, int tier) {
        String key = KEY + "value." + track.id();
        List<UpgradeStat> stats = UpgradeStat.of(track);
        if (stats.isEmpty()) {
            return Component.translatable(key);
        }
        String figure = stats.getFirst().figure(tier);
        if (stats.getFirst().one(figure)) {
            return Component.translatable(key + "_one", figure);
        }
        return UpgradeStat.extra(track, tier)
                .map(extra -> Component.translatable(key + ".extra", figure, extra.figure(tier)))
                .orElseGet(() -> Component.translatable(key, figure));
    }

    private static void consumable(Consumable consumable, List<SpecSheet.Rating> ratings) {
        RepairTuning tuning = RepairTuning.DEFAULT;
        ratings.add(dollars("price", consumable.price()));
        switch (consumable) {
            case FUEL_CAN -> {
                FuelTuning.Can can = FuelTuning.DEFAULT.can();
                ratings.add(rating("holds", "litres", number(can.litres())));
                ratings.add(rating("mass_empty", "count", number(can.emptyMass())));
                ratings.add(rating("mass_full", "count", number(can.fullMass())));
            }
            case RESERVE_FUEL_TANK -> ratings.add(rating("adds", "litres", number(tuning.reserveLitres())));
            case HULL_NANOBOTS -> ratings.add(rating("repairs", "hull", number(tuning.nanobotHp())));
            case HULL_NANOBOTS_MK2 -> ratings.add(rating("repairs", "hull", number(tuning.nanobotMk2Hp())));
            case HULL_NANOBOTS_MK3 ->
                ratings.add(rating("repairs", "hull_share", number(tuning.nanobotMk3Share() * 100f)));
            case DYNAMITE -> ratings.add(rating("clears", "cube", cube(tuning.dynamiteRadius())));
            case PLASTIC_EXPLOSIVES -> ratings.add(rating("clears", "cube", cube(tuning.plasticRadius())));
            case BLASTING_CHARGE -> {
                ratings.add(rating("clears_below", "slabs", tuning.chargeDepth()));
                ratings.add(rating("clears_ahead", "slabs", tuning.chargeSideDepth()));
                ratings.add(rating("fuse", "seconds", number(tuning.chargeFuseTicks() / 20f)));
            }
            case SHAPED_CHARGE -> {
                ratings.add(rating("clears_below", "slabs", tuning.shapedDepth()));
                ratings.add(rating("clears_ahead", "slabs", tuning.shapedSideDepth()));
                ratings.add(rating("fuse", "seconds", number(tuning.chargeFuseTicks() / 20f)));
            }
            case QUANTUM_TELEPORTER ->
                ratings.add(rating("scatter", "metres", number((float) tuning.quantumScatter())));
            case AIR_CANISTER -> ratings.add(rating("adds", "seconds", number(SuitTuning.DEFAULT.canisterSeconds())));
            case HAND_DRILL -> drill(HandDrill.HAND_DRILL, ratings);
            case ROCK_DRILL -> drill(HandDrill.ROCK_DRILL, ratings);
            case THROWN_CHARGE -> {
                // Its own blast, not the pod charge's it shares a kind with: the face it lands on, floor or wall.
                ThrownKitTuning.Charge charge = ThrownKitTuning.DEFAULT.charge();
                int across = 2 * charge.blastRadius() + 1;
                ratings.add(
                        charge.depth() == 1
                                ? rating("clears", "face_deep_one", across, across)
                                : rating("clears", "face_deep", across, across, charge.depth()));
                ratings.add(rating("fuse", "seconds", number(charge.fuseTicks() / 20f)));
            }
            case THROWN_FLARE -> {
                // The burn runs from landing, where the flare stands its light; the reach is a radius round it.
                ThrownKitTuning.Flare flare = ThrownKitTuning.DEFAULT.flare();
                ratings.add(rating("burns", "seconds_from_landing", number(flare.burnTicks() / 20f)));
                ratings.add(rating("no_grabs", "block_radius", number((float) flare.keepOffBlocks())));
            }
            case THROWN_DECOY -> {
                // The noise runs from landing; the pull is a radius round where the decoy lies.
                ThrownKitTuning.Decoy decoy = ThrownKitTuning.DEFAULT.decoy();
                ratings.add(rating("rings", "seconds_from_landing", number(decoy.noiseTicks() / 20f)));
                ratings.add(rating("pulls", "block_radius", number((float) decoy.pullBlocks())));
            }
            case MATTER_TRANSMITTER, TETHER, BOLT_DRIVER, BOLT, TOW_CABLE -> {}
        }
    }

    /**
     * One row for each layer a drill cuts, with its time a block there (#1647); its uses show as the sheet's own
     * DURABILITY row.
     */
    private static void drill(HandDrill drill, List<SpecSheet.Rating> ratings) {
        for (int layer = 1; layer <= drill.tier().reach(); layer++) {
            ratings.add(new SpecSheet.Rating(
                    Component.translatable(KEY + "rating.cuts_layer", layer),
                    Component.translatable(KEY + "unit.seconds_a_block", number(drill.ticksIn(layer) / 20f))));
        }
    }

    /** A rating in dollars, its unit key named whole so the money gate reads its figure. */
    private static SpecSheet.Rating dollars(String label, long amount) {
        return new SpecSheet.Rating(
                Component.translatable(KEY + "rating." + label),
                Component.translatable(KEY + "unit.dollars", Money.format(amount)));
    }

    private static SpecSheet.Rating rating(String label, String value, Object... args) {
        return new SpecSheet.Rating(
                Component.translatable(KEY + "rating." + label), Component.translatable(KEY + "unit." + value, args));
    }

    /** The edge of the cube of blocks a blast with {@code radius} clears on each axis, as "3 x 3 x 3". */
    private static String cube(int radius) {
        int side = 2 * radius + 1;
        return side + " x " + side + " x " + side;
    }

    /** A figure without a trailing {@code .0}: 4 for 4.0, 2.8 for 2.8. */
    private static String number(float value) {
        // Rounded to two places first, so a product such as 100 * 1.7 never prints as 169.99998.
        float rounded = Math.round(value * 100f) / 100f;
        return rounded == Math.rint(rounded) ? Long.toString((long) rounded) : Float.toString(rounded);
    }
}
