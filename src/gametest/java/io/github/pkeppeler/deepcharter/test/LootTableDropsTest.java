package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.sound.phonograph.PhonographRegistry;
import io.github.pkeppeler.deepcharter.sound.phonograph.Recording;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The drops of every loot table the mod ships, from the real {@code LootTable} with fixed seeds (#469). The tables are in the 26.3 format;
 * the pre-26.3 {@code conditions} and {@code functions} keys load without error and are ignored, so only a roll shows that a condition or a
 * count applies. No shipped table reads the tool, so silk touch and fortune change nothing, and a test pins that too.
 */
public class LootTableDropsTest {
    /** The one item that each single-item block drops: independent literals, not read from the registry. */
    private static final Map<String, String> SINGLE_DROP = Map.ofEntries(
            Map.entry("basalt_outcrop", "basalt_outcrop"),
            Map.entry("pad_plate", "pad_plate"),
            Map.entry("bronzium_ore", "bronzium"),
            Map.entry("cicatrium_ore", "cicatrium"),
            Map.entry("cobaltium_ore", "cobaltium"),
            Map.entry("einsteinium_ore", "einsteinium"),
            Map.entry("fermium_ore", "fermium"),
            Map.entry("fungal_felt", "fungal_felt"),
            Map.entry("fungal_stalk", "fungal_stalk"),
            Map.entry("goldium_ore", "goldium"),
            Map.entry("mendelevium_ore", "mendelevium"),
            Map.entry("nobelium_ore", "nobelium"),
            Map.entry("lawrencium_ore", "lawrencium"),
            Map.entry("emerald_ore", "emerald"),
            Map.entry("ruby_ore", "ruby"),
            Map.entry("rutherfordium_ore", "rutherfordium"),
            Map.entry("dubnium_ore", "dubnium"),
            Map.entry("scoria", "scoria"),
            Map.entry("phosphorite", "phosphorite"),
            Map.entry("vault_bone", "vault_bone"),
            Map.entry("cold_bronze", "cold_bronze"),
            Map.entry("mask_heap", "mask_heap"),
            Map.entry("hearth_soot", "hearth_soot"),
            Map.entry("watching_eye", "watching_eye"),
            Map.entry("artery", "artery"),
            Map.entry("great_stalk", "fungal_stalk"),
            Map.entry("great_stalk_cap", "fungal_stalk"),
            Map.entry("ironium_ore", "ironium"),
            Map.entry("ochre_regolith", "ochre_regolith"),
            Map.entry("phonograph", "phonograph"),
            Map.entry("platinium_ore", "platinium"),
            Map.entry("plinth", "plinth"),
            Map.entry("regolith", "regolith"),
            Map.entry("regolith_packed", "regolith_packed"),
            Map.entry("regolith_rock", "regolith_rock"),
            Map.entry("silverium_ore", "silverium"),
            Map.entry("slag_brick", "slag_brick"),
            Map.entry("salvage_timber", "salvage_timber"),
            Map.entry("timber_beam", "timber_beam"),
            Map.entry("timber_post", "timber_post"),
            Map.entry("stalk_planks", "stalk_planks"),
            Map.entry("stalk_button", "stalk_button"),
            Map.entry("stalk_door", "stalk_door"),
            Map.entry("stalk_fence", "stalk_fence"),
            Map.entry("stalk_fence_gate", "stalk_fence_gate"),
            Map.entry("stalk_pressure_plate", "stalk_pressure_plate"),
            Map.entry("stalk_sign", "stalk_sign"),
            Map.entry("stalk_slab", "stalk_slab"),
            Map.entry("stalk_stairs", "stalk_stairs"),
            Map.entry("stalk_trapdoor", "stalk_trapdoor"),
            Map.entry("packed_shale", "packed_shale"),
            Map.entry("packed_shale_rubble", "packed_shale_rubble"),
            Map.entry("hardpan", "hardpan"),
            Map.entry("black_shale", "black_shale"),
            Map.entry("lunch_pail", "lunch_pail"),
            Map.entry("light_tower", "light_tower"),
            Map.entry("prayer_card", "prayer_card"),
            Map.entry("green_shale", "green_shale"),
            Map.entry("green_shale_rubble", "green_shale_rubble"),
            Map.entry("basalt_core", "basalt_core"),
            Map.entry("siltstone", "siltstone"),
            Map.entry("hornfels", "hornfels"),
            Map.entry("chalcedony", "chalcedony"),
            Map.entry("lattice_crystal", "lattice_crystal"),
            Map.entry("damped_crystal", "damped_crystal"),
            Map.entry("crystal_cluster", "crystal_cluster"),
            Map.entry("crystal_thread", "crystal_thread"),
            Map.entry("columnar_basalt", "columnar_basalt"),
            Map.entry("glowcap", "glowcap"),
            Map.entry("parasol_stem", "fungal_stalk"),
            Map.entry("parasol_ring", "fungal_stalk"),
            Map.entry("parasol_gills", "fungal_stalk"),
            Map.entry("parasol_cap", "fungal_stalk"),
            Map.entry("parasol_rim", "fungal_stalk"),
            Map.entry("fungal_flare", "fungal_stalk"),
            Map.entry("spire", "fungal_stalk"),
            Map.entry("spire_tip", "fungal_stalk"),
            Map.entry("spire_base", "fungal_stalk"));

    /** The salvage crate's pools: item to its fewest and most per roll. */
    private record Range(String item, int min, int max) {}

    private static final List<Range> CRATE = List.of(
            new Range("deepcharter:salvage_timber", 1, 3),
            new Range("minecraft:stick", 0, 2),
            new Range("deepcharter:salvage_cloth", 0, 1),
            new Range("deepcharter:scrap_iron", 0, 2),
            new Range("deepcharter:scrap_copper", 0, 2),
            new Range("minecraft:redstone", 0, 1),
            new Range("deepcharter:company_ration", 0, 1));

    /**
     * The crashed lander's blocks (#471): the chance of each bit of salvage a block of it holds, never more than one of
     * each. Most blocks hold nothing, as there are more than a thousand of them.
     */
    private static final Map<String, Map<String, Double>> LANDER = Map.of(
            "lander_hull",
            Map.of("deepcharter:scrap_iron", 0.007, "deepcharter:scrap_copper", 0.005, "minecraft:redstone", 0.003),
            "lander_strut",
            Map.of("deepcharter:scrap_iron", 0.01),
            "lander_canopy",
            Map.of("deepcharter:salvage_cloth", 0.04));

    private static final int LANDER_SEEDS = 20_000;

    /** Seeds 1 to this: seed 0 means "no seed" to a loot context, which then rolls from the world's random sequence. */
    private static final int SEEDS = 200;
    /** A blast so far from the block that its survival chance (1 over the radius) is about one in a million. */
    private static final float FAR_BLAST = 1_000_000f;

    @GameTest
    public void everyShippedLootTableIsCoveredHere(GameTestHelper helper) {
        Set<String> shipped = new TreeSet<>();
        helper.getLevel()
                .getServer()
                .reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.LOOT_TABLE)
                .listElementIds()
                .map(ResourceKey::identifier)
                .filter(id -> id.getNamespace().equals(DeepCharter.MOD_ID))
                .forEach(id -> shipped.add(id.getPath()));
        Set<String> covered = new TreeSet<>();
        SINGLE_DROP.keySet().forEach(path -> covered.add("blocks/" + path));
        LANDER.keySet().forEach(path -> covered.add("blocks/" + path));
        covered.add("blocks/salvage_crate");
        covered.add("chests/wreck_locker");
        for (FindKind kind : FindKind.values()) {
            covered.add("blocks/" + kind.blockId().getPath());
        }
        covered.add("blocks/cave_crate");
        covered.add("blocks/" + BuriedScrap.ID.getPath());
        covered.add(TIER_2_UNIT);
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            covered.add("crates/deep_layer_" + layer);
        }
        if (!shipped.equals(covered)) {
            throw helper.assertionException("the mod ships loot tables %s and this test covers %s", shipped, covered);
        }
        helper.succeed();
    }

    @GameTest
    public void aLanderBlockHoldsItsSalvageAtItsChanceAndNothingElse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        new TreeMap<>(LANDER).forEach((path, chances) -> {
            Map<String, Integer> found = new TreeMap<>();
            for (long seed = 1; seed <= LANDER_SEEDS; seed++) {
                for (ItemStack stack : roll(level, path, seed, null)) {
                    if (stack.getCount() != 1) {
                        throw helper.assertionException("%s seed %s drops %s at once", path, seed, stack);
                    }
                    found.merge(id(stack), 1, Integer::sum);
                }
                if (!roll(level, path, seed, FAR_BLAST).isEmpty()) {
                    throw helper.assertionException("%s seed %s survives a far blast", path, seed);
                }
            }
            if (!found.keySet().equals(chances.keySet())) {
                throw helper.assertionException("%s drops %s, expected %s", path, found.keySet(), chances.keySet());
            }
            chances.forEach((item, chance) -> {
                double share = found.getOrDefault(item, 0) / (double) LANDER_SEEDS;
                if (share < 0.7 * chance || share > 1.3 * chance) {
                    throw helper.assertionException(
                            "%s drops %s in %s of seeds, expected %s", path, item, share, chance);
                }
            });
        });
        helper.succeed();
    }

    @GameTest
    public void aSingleDropBlockDropsItsItemOnceOnEverySeed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        new TreeMap<>(SINGLE_DROP).forEach((path, item) -> {
            for (long seed = 1; seed <= SEEDS; seed++) {
                List<ItemStack> drops = roll(level, path, seed, null);
                if (!names(drops).equals(List.of("deepcharter:" + item))
                        || drops.getFirst().getCount() != 1) {
                    throw helper.assertionException(
                            "%s on seed %s should drop 1 of deepcharter:%s, it drops %s", path, seed, item, drops);
                }
            }
        });
        helper.succeed();
    }

    /**
     * #1614: the light tower drops from its footing (the default state, rolled above) and never from its lamp, so one
     * tower is one item.
     */
    @GameTest
    public void aLightTowerDropsNothingFromItsLamp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState lamp = LightTowerRegistry.LIGHT_TOWER
                .defaultBlockState()
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        for (long seed = 1; seed <= SEEDS; seed++) {
            List<ItemStack> drops = rollState(level, "light_tower", lamp, seed);
            if (!drops.isEmpty()) {
                throw helper.assertionException("a light tower's lamp dropped %s on seed %d", names(drops), seed);
            }
        }
        helper.succeed();
    }

    /** #1659: a find block drops one find of its kind on every seed, and its six between them. */
    @GameTest
    public void aFindBlockDropsOneFindOfItsKind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (FindKind kind : FindKind.values()) {
            Set<String> seen = new TreeSet<>();
            for (long seed = 1; seed <= SEEDS * 4; seed++) {
                List<ItemStack> drops = roll(level, kind.blockId().getPath(), seed, null);
                boolean ofKind = drops.size() == 1
                        && drops.getFirst().getCount() == 1
                        && FindRegistry.findOf(drops.getFirst())
                                .map(find -> find.kind() == kind)
                                .orElse(false);
                if (!ofKind) {
                    throw helper.assertionException("a %s block dropped %s on seed %d", kind, names(drops), seed);
                }
                seen.addAll(names(drops));
            }
            Set<String> six = new TreeSet<>();
            Find.of(kind).forEach(find -> six.add(find.itemId().toString()));
            if (!seen.equals(six)) {
                throw helper.assertionException("a %s block dropped only %s of %s", kind, seen, six);
            }
        }
        helper.succeed();
    }

    /**
     * #1959: buried scrap drops one or two scrap iron or scrap copper on every seed, both kinds and both counts between
     * them, and nothing to a far blast.
     */
    @GameTest
    public void buriedScrapDropsOneOrTwoScrapOfOneKind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        String path = BuriedScrap.ID.getPath();
        Set<String> seen = new TreeSet<>();
        for (long seed = 1; seed <= SEEDS; seed++) {
            List<ItemStack> drops = roll(level, path, seed, null);
            List<String> names = names(drops);
            boolean scrap = drops.size() == 1
                    && (names.equals(List.of("deepcharter:scrap_iron"))
                            || names.equals(List.of("deepcharter:scrap_copper")))
                    && drops.getFirst().getCount() >= 1
                    && drops.getFirst().getCount() <= 2;
            if (!scrap) {
                throw helper.assertionException("buried scrap dropped %s on seed %d", drops, seed);
            }
            seen.add(names.getFirst() + " x" + drops.getFirst().getCount());
            if (!roll(level, path, seed, FAR_BLAST).isEmpty()) {
                throw helper.assertionException("buried scrap dropped something to a far blast on seed %d", seed);
            }
        }
        if (seen.size() != 4) {
            throw helper.assertionException("buried scrap dropped only %s over %d seeds", seen, SEEDS);
        }
        helper.succeed();
    }

    /**
     * {@code survives_explosion} keeps a drop with the chance of 1 over the blast radius: a radius of 1 keeps it
     * always, a far blast loses it.
     */
    @GameTest
    public void aBlastAtTheBlockKeepsTheDropAndAFarBlastLosesIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        new TreeMap<>(SINGLE_DROP).forEach((path, item) -> {
            for (long seed = 1; seed <= SEEDS; seed++) {
                List<String> near = names(roll(level, path, seed, 1f));
                if (!near.equals(List.of("deepcharter:" + item))) {
                    throw helper.assertionException(
                            "%s on seed %s with blast radius 1 should drop [deepcharter:%s], it drops %s",
                            path, seed, item, near);
                }
                List<String> far = names(roll(level, path, seed, FAR_BLAST));
                if (!far.isEmpty()) {
                    throw helper.assertionException(
                            "%s on seed %s with blast radius %s should drop nothing, it drops %s",
                            path, seed, FAR_BLAST, far);
                }
            }
        });
        helper.succeed();
    }

    @GameTest
    public void theSalvageCrateDropsEachItemWithinItsCountAndReachesBothEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Map<String, Set<Integer>> seen = new TreeMap<>();
        Set<String> known = new TreeSet<>();
        CRATE.forEach(range -> known.add(range.item()));
        // The rare cylinder is not in CRATE: its own tests below count it.
        known.add("deepcharter:wax_cylinder");
        for (long seed = 1; seed <= SEEDS; seed++) {
            List<ItemStack> drops = roll(level, "salvage_crate", seed, null);
            for (Range range : CRATE) {
                int count = drops.stream()
                        .filter(stack -> id(stack).equals(range.item()))
                        .mapToInt(ItemStack::getCount)
                        .sum();
                if (count < range.min() || count > range.max()) {
                    throw helper.assertionException(
                            "salvage_crate seed %s drops %s of %s, expected %s to %s",
                            seed, count, range.item(), range.min(), range.max());
                }
                seen.computeIfAbsent(range.item(), key -> new TreeSet<>()).add(count);
            }
            for (ItemStack stack : drops) {
                if (!known.contains(id(stack))) {
                    throw helper.assertionException(
                            "salvage_crate seed %s drops %s, which is not in its table", seed, id(stack));
                }
            }
        }
        for (Range range : CRATE) {
            Set<Integer> counts = new TreeSet<>();
            for (int count = range.min(); count <= range.max(); count++) {
                counts.add(count);
            }
            if (!Objects.requireNonNull(seen.get(range.item()), "seen.get(range.item()) is absent")
                    .equals(counts)) {
                throw helper.assertionException(
                        "salvage_crate drops %s in counts %s over %s seeds, expected every count of %s",
                        range.item(), seen.get(range.item()), SEEDS, counts);
            }
        }
        helper.succeed();
    }

    /** The ration pool: one at most per crate, and over the seeds some crate holds one. */
    @GameTest
    public void theSalvageCrateSometimesHoldsOneCompanyRation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int holding = 0;
        for (long seed = 1; seed <= SEEDS; seed++) {
            int rations = roll(level, "salvage_crate", seed, null).stream()
                    .filter(stack -> id(stack).equals("deepcharter:company_ration"))
                    .mapToInt(ItemStack::getCount)
                    .sum();
            if (rations > 1) {
                throw helper.assertionException("salvage_crate seed %s holds %s rations, at most 1", seed, rations);
            }
            holding += rations;
        }
        if (holding == 0) {
            throw helper.assertionException("no salvage crate of %s seeds holds a Company ration", SEEDS);
        }
        helper.succeed();
    }

    @GameTest
    public void aFarBlastLosesTheWholeSalvageCrate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (long seed = 1; seed <= SEEDS; seed++) {
            List<String> far = names(roll(level, "salvage_crate", seed, FAR_BLAST));
            if (!far.isEmpty()) {
                throw helper.assertionException(
                        "salvage_crate seed %s with blast radius %s should drop nothing, it drops %s",
                        seed, FAR_BLAST, far);
            }
        }
        helper.succeed();
    }

    /**
     * The two recordings that are the colony's alone (LORE guardrail 6: a child's rhyme is not for the deep): in no
     * loot table.
     */
    private static final Set<Recording> COLONY_ONLY = Set.of(Recording.EDISON_DOLL, Recording.VOLTA_NURSERY_RHYME);

    /** The recordings a wreck locker or a salvage crate can hold: every one but the colony's own. */
    private static final Set<Recording> FOUND = Arrays.stream(Recording.values())
            .filter(recording -> !COLONY_ONLY.contains(recording))
            .collect(Collectors.toUnmodifiableSet());

    /**
     * A rare find is measured over many more seeds than the common drops: enough that each of the recordings (eight since #946) comes up
     * about 60 times in the crates, whose cylinder is the rarer.
     */
    private static final int RARE_SEEDS = 12000;

    /** The salvage crate's cylinder: a few in a hundred crates, a single one, and any of the recordings. */
    @GameTest(maxTicks = 400)
    public void aSalvageCrateRarelyDropsOneWaxCylinder(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Map<Recording, Integer> found = new TreeMap<>();
        int crates = 0;
        for (long seed = 1; seed <= RARE_SEEDS; seed++) {
            List<ItemStack> cylinders = cylinders(roll(level, "salvage_crate", seed, null));
            if (cylinders.size() > 1) {
                throw helper.assertionException("salvage_crate seed %s drops %s cylinders", seed, cylinders.size());
            }
            for (ItemStack cylinder : cylinders) {
                crates++;
                found.merge(recording(helper, cylinder), 1, Integer::sum);
            }
        }
        expectRare(helper, "salvage_crate", crates, RARE_SEEDS, 0.03, 0.05, found);
        helper.succeed();
    }

    /**
     * The wreck's locker (#1678's barrel, #1653): its Einsteinium, its own cylinder in 30% of bays as before, a
     * layer 2 deep crate's roll, whose 8% cylinder can make a second, so 0.38 cylinders a bay, and the hold's best
     * ({@link #aWreckLockerHoldsTheHoldsBest}).
     */
    @GameTest(maxTicks = 400)
    public void aWreckLockerHoldsItsCylinderAndADeepCratesRoll(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<String> allowed = new TreeSet<>(crateItemsOf(2));
        allowed.add("deepcharter:einsteinium");
        allowed.add(HOLD_ORE);
        allowed.addAll(HOLD_CONSUMABLES);
        Map<Recording, Integer> found = new TreeMap<>();
        int held = 0;
        for (long seed = 1; seed <= RARE_SEEDS; seed++) {
            List<ItemStack> loot = lockerLoot(level, seed);
            if (loot.isEmpty()) {
                throw helper.assertionException("the wreck locker on seed %s is empty", seed);
            }
            for (ItemStack stack : loot) {
                if (!allowed.contains(id(stack))) {
                    throw helper.assertionException("the wreck locker on seed %s holds %s", seed, id(stack));
                }
            }
            List<ItemStack> cylinders = cylinders(loot);
            if (cylinders.size() > 2) {
                throw helper.assertionException(
                        "the wreck locker on seed %s holds %s cylinders", seed, cylinders.size());
            }
            for (ItemStack cylinder : cylinders) {
                held++;
                found.merge(recording(helper, cylinder), 1, Integer::sum);
            }
        }
        expectRare(helper, "wreck_locker", held, RARE_SEEDS, 0.34, 0.42, found);
        helper.succeed();
    }

    /**
     * #1679: every bay's locker holds the Einsteinium that restoring its Prospector takes, so the crew that reaches a
     * wreck can restore it. Layer 2's ore gives one Einsteinium in about 91 runs of a Mole
     * (EconomyAffordabilityTest), which no crew waits for. Exactly that much, so a locker is no seam to sell.
     */
    @GameTest
    public void aWreckLockerHoldsTheEinsteiniumThatRestoringItsProspectorTakes(GameTestHelper helper) {
        HangarTuning.Catalyst catalyst = HangarTuning.DEFAULT
                .restoreCost(Chassis.PROSPECTOR)
                .catalyst()
                .orElseThrow(() -> helper.assertionException("the Prospector restore takes no catalyst"));
        if (catalyst.ore() != OreType.EINSTEINIUM) {
            throw helper.assertionException("the Prospector restore takes %s, not Einsteinium", catalyst.ore());
        }
        for (long seed = 1; seed <= SEEDS; seed++) {
            int held = lockerLoot(helper.getLevel(), seed).stream()
                    .filter(stack -> stack.is(OreRegistry.item(catalyst.ore())))
                    .mapToInt(ItemStack::getCount)
                    .sum();
            if (held != catalyst.count()) {
                throw helper.assertionException(
                        "the wreck locker on seed %s holds %s Einsteinium, the Prospector restore takes %s",
                        seed, held, catalyst.count());
            }
        }
        helper.succeed();
    }

    /** The hold's ore in a wreck locker: layer 2's dearest (#1445). */
    private static final String HOLD_ORE = "deepcharter:cicatrium";

    /** The hold's high-tier consumables in a wreck locker, one a locker. */
    private static final Set<String> HOLD_CONSUMABLES = Set.of(
            "deepcharter:quantum_teleporter",
            "deepcharter:plastic_explosives",
            "deepcharter:reserve_fuel_tank",
            "deepcharter:hull_nanobots");

    /**
     * #1678: the locker also holds the Prospector's hold's best, worth the dive to layer 2's floor: one Cicatrium (the
     * restore's money), one high-tier consumable, and a part unit in 35% of lockers, which with the deep crate's 8%
     * makes one in about 0.40.
     */
    @GameTest(maxTicks = 400)
    public void aWreckLockerHoldsTheHoldsBest(GameTestHelper helper) {
        int withPart = 0;
        for (long seed = 1; seed <= RARE_SEEDS; seed++) {
            List<ItemStack> loot = lockerLoot(helper.getLevel(), seed);
            int ore = loot.stream()
                    .filter(stack -> id(stack).equals(HOLD_ORE))
                    .mapToInt(ItemStack::getCount)
                    .sum();
            if (ore != 1) {
                throw helper.assertionException("the wreck locker on seed %s holds %s Cicatrium, not 1", seed, ore);
            }
            if (loot.stream().noneMatch(stack -> HOLD_CONSUMABLES.contains(id(stack)))) {
                throw helper.assertionException("the wreck locker on seed %s holds no high-tier consumable", seed);
            }
            if (loot.stream().anyMatch(stack -> id(stack).endsWith("_unit"))) {
                withPart++;
            }
        }
        double share = (double) withPart / RARE_SEEDS;
        if (share < 0.36 || share > 0.44) {
            throw helper.assertionException(
                    "the wreck locker holds a part unit in %s of %s rolls (%s), expected about 0.40",
                    withPart, RARE_SEEDS, share);
        }
        helper.succeed();
    }

    private static void expectRare(
            GameTestHelper helper,
            String table,
            int cylinders,
            int rolls,
            double least,
            double most,
            Map<Recording, Integer> found) {
        double share = (double) cylinders / rolls;
        if (share < least || share > most) {
            throw helper.assertionException(
                    "%s drops a cylinder in %s of %s rolls (%s), expected between %s and %s",
                    table, cylinders, rolls, share, least, most);
        }
        if (!found.keySet().equals(FOUND)) {
            throw helper.assertionException(
                    "%s drops the recordings %s, expected every one but the colony's own: %s", table, found, FOUND);
        }
        // Each recording is as likely as the next: one in however many there are, give or take 40 per cent. A doubled
        // weight is 78 per cent over and a halved one 47 per cent under, so either fails, and so does a table that
        // drops only the first few.
        double each = 1.0 / FOUND.size();
        for (Map.Entry<Recording, Integer> entry : found.entrySet()) {
            double of = (double) entry.getValue() / cylinders;
            if (of < each * 0.6 || of > each * 1.4) {
                throw helper.assertionException(
                        "%s drops %s in %s of its cylinders, expected about %s", table, entry.getKey(), of, each);
            }
        }
    }

    /**
     * The cylinders among drops; any of them carries one recording of the cylinders' own set and nothing else on it.
     */
    private static List<ItemStack> cylinders(List<ItemStack> drops) {
        return drops.stream()
                .filter(stack -> stack.is(PhonographRegistry.WAX_CYLINDER))
                .toList();
    }

    private static Recording recording(GameTestHelper helper, ItemStack cylinder) {
        Recording recording = cylinder.get(PhonographRegistry.RECORDING);
        if (recording == null
                || cylinder.getCount() != 1
                || cylinder.getComponentsPatch().size() > 1) {
            throw helper.assertionException("a dropped cylinder is not a lone recording: %s", cylinder);
        }
        return recording;
    }

    /** What each layer's deep crate table (#1653) can hold, by item id. */
    private static final Map<Integer, Set<String>> CRATE_ITEMS = Map.of(
            1,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:salvage_cloth",
                    "deepcharter:thrown_flare",
                    "deepcharter:blasting_charge",
                    "deepcharter:company_ration"),
            2,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "minecraft:redstone",
                    "deepcharter:thrown_flare",
                    "deepcharter:blasting_charge",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots"),
            3,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:air_canister",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots",
                    "deepcharter:thrown_decoy",
                    "deepcharter:bolt"),
            4,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:air_canister",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots",
                    "deepcharter:thrown_decoy",
                    "deepcharter:bolt"),
            5,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:air_canister",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots",
                    "deepcharter:thrown_decoy",
                    "deepcharter:bolt"),
            6,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:air_canister",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots",
                    "deepcharter:thrown_decoy",
                    "deepcharter:bolt"),
            7,
            crateItems(
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "deepcharter:air_canister",
                    "deepcharter:shaped_charge",
                    "deepcharter:hull_nanobots",
                    "deepcharter:thrown_decoy",
                    "deepcharter:bolt"));

    /** A layer's filler, and what every crate table can add: a survey slip, a part unit and a wax cylinder. */
    private static Set<String> crateItems(String... filler) {
        Set<String> items = new TreeSet<>(List.of(filler));
        items.add("deepcharter:survey_slip");
        items.add("deepcharter:wax_cylinder");
        for (String unit : List.of("drill", "hull", "engine", "fuel_tank", "cargo_bay", "scanner")) {
            items.add("deepcharter:" + unit + "_unit");
        }
        return items;
    }

    /** The share of a layer's crates that hold a survey slip, and one that holds a part unit, as the tables say. */
    private static final Map<Integer, double[]> CRATE_SHARES = Map.of(
            1, new double[] {0.35, 0.06},
            2, new double[] {0.4, 0.08},
            3, new double[] {0.45, 0.1},
            4, new double[] {0.5, 0.12},
            5, new double[] {0.55, 0.14},
            6, new double[] {0.6, 0.16},
            7, new double[] {0.65, 0.18});

    /** The highest tier a part unit comes in (#1653): the ladders of the six unit tracks reach tier 3. */
    private static final int TOP_UNIT_TIER = 3;

    /** The tier of a layer's crate's unit: its layer's, up to {@link #TOP_UNIT_TIER} (layer 4's are tier 3, #2162). */
    private static int unitTierOf(int layer) {
        return Math.min(layer, TOP_UNIT_TIER);
    }

    private static final int CRATE_SEEDS = 3000;

    private static Set<String> crateItemsOf(int layer) {
        return Objects.requireNonNull(CRATE_ITEMS.get(layer), () -> "no crate table for layer " + layer);
    }

    private static double[] sharesOf(int layer) {
        return Objects.requireNonNull(CRATE_SHARES.get(layer), () -> "no crate shares for layer " + layer);
    }

    /**
     * #1653: each layer's deep crate holds its layer's filler, a survey slip in about its share of crates, a part unit
     * in a rarer share, and the unit is of the layer's tier.
     */
    @GameTest(maxTicks = 400)
    public void eachLayersCrateHoldsItsFillerSlipsAndUnitsOfItsTier(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            int slips = 0;
            int units = 0;
            for (long seed = 1; seed <= CRATE_SEEDS; seed++) {
                List<ItemStack> loot = crateLoot(level, "crates/deep_layer_" + layer, seed, Vec3.ZERO);
                for (ItemStack stack : loot) {
                    if (!crateItemsOf(layer).contains(id(stack))) {
                        throw helper.assertionException("a layer %d crate on seed %d holds %s", layer, seed, id(stack));
                    }
                    if (stack.is(ScannerRegistry.SURVEY_SLIP)) {
                        slips++;
                    }
                    if (PartUnits.trackOf(stack).isPresent()) {
                        units++;
                        if (PartUnits.tierOf(stack) != unitTierOf(layer)) {
                            throw helper.assertionException(
                                    "a layer %d crate holds a tier %d unit", layer, PartUnits.tierOf(stack));
                        }
                        // The tier shows in the inventory, not only in the tooltip.
                        String name = stack.getHoverName().getString();
                        if (layer > 1 && !name.endsWith("Tier " + unitTierOf(layer))) {
                            throw helper.assertionException("a tier %d unit is named '%s'", unitTierOf(layer), name);
                        }
                    }
                }
            }
            double[] shares = sharesOf(layer);
            expectShare(helper, "survey slips in layer " + layer + " crates", slips, shares[0], 0.04);
            expectShare(helper, "part units in layer " + layer + " crates", units, shares[1], 0.025);
        }
        helper.succeed();
    }

    /** The tier 2 part table that layer 2's crate and the wreck locker both draw on, so the two never drift apart. */
    private static final String TIER_2_UNIT = "parts/tier_2_unit";

    /**
     * #1678: the shared tier 2 part table gives one part unit on every seed, of tier 2 and named so, and each of the
     * six tracks between them.
     */
    @GameTest
    public void theTier2PartTableGivesOneTier2UnitOfEachTrack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<String> seen = new TreeSet<>();
        for (long seed = 1; seed <= SEEDS; seed++) {
            List<ItemStack> loot = crateLoot(level, TIER_2_UNIT, seed, Vec3.ZERO);
            if (loot.size() != 1 || PartUnits.trackOf(loot.getFirst()).isEmpty()) {
                throw helper.assertionException("the tier 2 part table on seed %d gives %s", seed, loot);
            }
            ItemStack unit = loot.getFirst();
            String name = unit.getHoverName().getString();
            if (PartUnits.tierOf(unit) != 2 || !name.endsWith("Tier 2")) {
                throw helper.assertionException(
                        "the tier 2 part table gives a tier %d unit named '%s'", PartUnits.tierOf(unit), name);
            }
            seen.add(id(unit));
        }
        Set<String> tracks = new TreeSet<>(crateItemsOf(2));
        tracks.removeIf(item -> !item.endsWith("_unit"));
        if (!seen.equals(tracks)) {
            throw helper.assertionException("the tier 2 part table gives %s, expected %s", seen, tracks);
        }
        helper.succeed();
    }

    /** #1653: a deep crate rolls the table of the layer its state names, so a crate cave's crates follow its layer. */
    @GameTest
    public void aDeepCrateRollsTheTableOfItsLayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            BlockState crate = LayerBlocks.CAVE_CRATE.in(layer, Direction.NORTH);
            for (long seed = 1; seed <= SEEDS; seed++) {
                LootParams params = new LootParams.Builder(level)
                        .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                        .withParameter(LootContextParams.BLOCK_STATE, crate)
                        .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                        .create(LootContextParamSets.BLOCK);
                List<ItemStack> loot = level
                        .getServer()
                        .reloadableRegistries()
                        .getLootTable(LayerBlocks.CAVE_CRATE.getLootTable().orElseThrow())
                        .getRandomItems(params, seed)
                        .stream()
                        .filter(stack -> !stack.isEmpty())
                        .toList();
                if (loot.isEmpty()) {
                    throw helper.assertionException("a layer %d deep crate on seed %d is empty", layer, seed);
                }
                for (ItemStack stack : loot) {
                    if (!crateItemsOf(layer).contains(id(stack))) {
                        throw helper.assertionException(
                                "a layer %d deep crate on seed %d holds %s", layer, seed, id(stack));
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * #1653: a salvage crate a claim shaft leaves in a cache (its cache state, the shaft band's layer) also rolls that
     * layer's deep crate: its items, its units' tier and its slip share. A pressed crate a player places, even at the
     * same depth, has cache 0 and does not, so deep loot cannot be farmed from spoil.
     */
    @GameTest(maxTicks = 600)
    public void aCachedSalvageCrateAlsoRollsItsLayersCrate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 deep = new Vec3(0, -100, 0);
        BlockState placed = SurfaceBlocks.SALVAGE_CRATE.defaultBlockState();
        Set<String> ownItems = new TreeSet<>();
        int pressed = 0;
        for (long seed = 1; seed <= CRATE_SEEDS; seed++) {
            List<ItemStack> loot = crateLoot(level, "blocks/salvage_crate", seed, deep, placed);
            pressed += slips(loot);
            loot.forEach(stack -> ownItems.add(id(stack)));
        }
        if (pressed != 0) {
            throw helper.assertionException("a placed salvage crate held %d survey slips", pressed);
        }
        for (int layer = 1; layer <= 3; layer++) {
            BlockState cached = placed.setValue(SurfaceBlocks.CACHE, layer);
            Set<String> allowed = new TreeSet<>(ownItems);
            allowed.addAll(crateItemsOf(layer));
            int slips = 0;
            int units = 0;
            for (long seed = 1; seed <= CRATE_SEEDS; seed++) {
                for (ItemStack stack : crateLoot(level, "blocks/salvage_crate", seed, deep, cached)) {
                    if (!allowed.contains(id(stack))) {
                        throw helper.assertionException(
                                "a cache %d salvage crate on seed %d holds %s", layer, seed, id(stack));
                    }
                    if (stack.is(ScannerRegistry.SURVEY_SLIP)) {
                        slips++;
                    }
                    if (PartUnits.trackOf(stack).isPresent()) {
                        units++;
                        if (PartUnits.tierOf(stack) != layer) {
                            throw helper.assertionException(
                                    "a cache %d salvage crate holds a tier %d unit", layer, PartUnits.tierOf(stack));
                        }
                    }
                }
            }
            if (units == 0) {
                throw helper.assertionException("no cache %d salvage crate held its layer's unit", layer);
            }
            expectShare(helper, "survey slips in cache " + layer + " salvage crates", slips, sharesOf(layer)[0], 0.04);
        }
        helper.succeed();
    }

    private static int slips(List<ItemStack> loot) {
        return (int) loot.stream()
                .filter(stack -> stack.is(ScannerRegistry.SURVEY_SLIP))
                .count();
    }

    private static void expectShare(GameTestHelper helper, String what, int count, double share, double tolerance) {
        double measured = (double) count / CRATE_SEEDS;
        if (Math.abs(measured - share) > tolerance) {
            throw helper.assertionException(
                    "%s: %d in %d rolls (%.3f), expected %.3f +- %.3f",
                    what, count, CRATE_SEEDS, measured, share, tolerance);
        }
    }

    /** A table of ours rolled at {@code origin}: a block table with its block's default state, any other as a chest. */
    private static List<ItemStack> crateLoot(ServerLevel level, String path, long seed, Vec3 origin) {
        return crateLoot(level, path, seed, origin, null);
    }

    /** As {@link #crateLoot(ServerLevel, String, long, Vec3)}, a block table with {@code state} when it is given. */
    private static List<ItemStack> crateLoot(
            ServerLevel level, String path, long seed, Vec3 origin, @Nullable BlockState state) {
        ResourceKey<LootTable> key =
                ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        LootParams.Builder builder = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, origin);
        LootParams params;
        if (path.startsWith("blocks/")) {
            var block = BuiltInRegistries.BLOCK.getValue(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path.substring("blocks/".length())));
            params = builder.withParameter(
                            LootContextParams.BLOCK_STATE, state == null ? block.defaultBlockState() : state)
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                    .create(LootContextParamSets.BLOCK);
        } else {
            params = builder.create(LootContextParamSets.CHEST);
        }
        return table.getRandomItems(params, seed).stream()
                .filter(stack -> !stack.isEmpty())
                .toList();
    }

    private static List<ItemStack> lockerLoot(ServerLevel level, long seed) {
        ResourceKey<LootTable> key = ResourceKey.create(
                Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "chests/wreck_locker"));
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .create(LootContextParamSets.CHEST);
        // Mixed, not the bare seed: neighbouring seeds' first draws are close, and the locker's cylinder pool is its
        // first draw (45% of 12000 neighbouring seeds held one against its 30%).
        return table.getRandomItems(params, HashCommon.mix(seed)).stream()
                .filter(stack -> !stack.isEmpty())
                .toList();
    }

    /** No shipped table reads the tool: a silk touch pick and a fortune pick drop what an empty hand does. */
    @GameTest
    public void theToolDoesNotChangeAnyDrop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<String> paths = new ArrayList<>(SINGLE_DROP.keySet());
        paths.add("salvage_crate");
        for (FindKind kind : FindKind.values()) {
            paths.add(kind.blockId().getPath());
        }
        for (String path : paths) {
            for (long seed = 1; seed <= 20; seed++) {
                List<String> bare = names(roll(level, path, seed, null));
                List<String> picked = names(roll(level, path, seed, null, new ItemStack(Items.DIAMOND_PICKAXE)));
                if (!bare.equals(picked)) {
                    throw helper.assertionException(
                            "%s on seed %s drops %s by hand and %s with a pickaxe", path, seed, bare, picked);
                }
            }
        }
        helper.succeed();
    }

    private static List<ItemStack> roll(ServerLevel level, String path, long seed, @Nullable Float blastRadius) {
        return roll(level, path, seed, blastRadius, ItemStack.EMPTY);
    }

    private static List<ItemStack> roll(
            ServerLevel level, String path, long seed, @Nullable Float blastRadius, ItemStack tool) {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
        ResourceKey<LootTable> key = block.getLootTable().orElseThrow();
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        LootParams.Builder builder = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .withParameter(LootContextParams.BLOCK_STATE, block.defaultBlockState())
                .withParameter(LootContextParams.TOOL, tool);
        if (blastRadius != null) {
            builder.withParameter(LootContextParams.EXPLOSION_RADIUS, blastRadius);
        }
        return table.getRandomItems(builder.create(LootContextParamSets.BLOCK), seed).stream()
                .filter(stack -> !stack.isEmpty())
                .toList();
    }

    private static List<ItemStack> rollState(ServerLevel level, String path, BlockState state, long seed) {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
        LootTable table = level.getServer()
                .reloadableRegistries()
                .getLootTable(block.getLootTable().orElseThrow());
        LootParams.Builder builder = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .withParameter(LootContextParams.BLOCK_STATE, state)
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY);
        return table.getRandomItems(builder.create(LootContextParamSets.BLOCK), seed).stream()
                .filter(stack -> !stack.isEmpty())
                .toList();
    }

    private static List<String> names(List<ItemStack> stacks) {
        return stacks.stream().map(LootTableDropsTest::id).sorted().toList();
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
