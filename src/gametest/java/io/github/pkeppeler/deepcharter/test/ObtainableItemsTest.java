package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.common.collect.Range;
import com.google.common.collect.RangeSet;
import com.google.common.collect.TreeRangeSet;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.hangar.CatalystShop;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import io.github.pkeppeler.deepcharter.layer.gen.ClaimShaftFeature;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import io.github.pkeppeler.deepcharter.layer.gen.StrataRule;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pad.PadTerminals;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodFuelItems;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.balance.Sources;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.BlockTransformer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.condition.NotCondition;
import net.minecraft.world.level.levelgen.material.condition.VerticalGradientCondition;
import net.minecraft.world.level.levelgen.material.condition.YCondition;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #1263 (ADR 0093): a recipe that needs or makes an item the campaign world has none of is not
 * loaded, so it cannot be crafted, while a tag ingredient with one listed member keeps its recipe; and the list in the
 * {@code deepcharter:obtainable} item tag is what the world yields, derived here from the world itself.
 *
 * <p>The derivation starts from what our code hands out (the terminals' sales, the handbook), the blocks the world is
 * made of (the campaign noise settings and the features of our biomes, the colony's structure files, the layer
 * structures as they generate, the colony's fill), the creatures our biomes and our code spawn, and the loot tables we
 * ship, and closes over: breaking a block (its loot table, with a tool that can harvest it), crafting (a recipe whose
 * every ingredient has an obtainable item and whose station is obtainable makes its results obtainable, but a station
 * counts only once a recipe made at it can be fed, #2133), placing a block item and breaking it again, a tool's block
 * transform (stripping a log), copper weathering, a bucket of a fluid the world holds, the composter, and fitting a
 * crafted unit to a pod, which gives up its part. It fails, naming the source to teach it, when the world holds
 * something it does not walk: a vanilla structure in one of our biomes, or a loot table of ours it cannot roll.
 *
 * <p>The same walk audits craftability (#1603): every item of ours is reached or named in {@link #UNOBTAINABLE} with
 * why, and every item a recipe of ours, a handbook step, a pod's tank or a terminal asks for is reached.
 *
 * <p>It also audits the layer order (#1856): the walk runs band by band, surface first, so each item is found first in
 * the shallowest band that yields it, and every cost the game asks for (the town's gate fuse, the hangar's Mole, a
 * pod's fuel, a handbook step, a restore's catalyst) must be paid from that band or one above it, unless {@link
 * #DEEP_COSTS} names it with why. A recipe's ingredients are checked for a source, not for a layer.
 */
public class ObtainableItemsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ObtainableItemsTest.class);
    private static final int NERVIUM_LAYER = 5;
    /** The spacing cell of the layer structures to read; {@code LayerStructuresTest} generates the same one. */
    private static final int CELL = LayerStructuresTest.CELL;
    /** Seeds 1 to this: seed 0 means "no seed" to a loot context. A drop of under about 5 % a roll may go unseen. */
    private static final int SEEDS = 64;
    /**
     * Seeds for a tool after the first that harvests a block: another tool changes a drop only where the table matches
     * it (shears take a cobweb whole), which is no chance roll.
     */
    private static final int OTHER_TOOL_SEEDS = 8;
    /**
     * A block with at most this many states is broken in each of them (a bed drops from its head half only); one with
     * more, in its default.
     */
    private static final int ALL_STATES_UP_TO = 32;

    private static final Identifier LIST_FILE =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tags/item/obtainable.json");

    private static boolean isVanilla(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(Identifier.DEFAULT_NAMESPACE);
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static boolean loaded(MinecraftServer server, String path) {
        return loaded(server, Identifier.withDefaultNamespace(path));
    }

    private static boolean loaded(MinecraftServer server, Identifier id) {
        return server.getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, id))
                .isPresent();
    }

    /**
     * Puts {@code stacks} in the 2 x 2 grid of the player's inventory, row by row, and reads what the result slot
     * offers.
     */
    private static ItemStack craftInHand(ServerPlayer player, List<ItemStack> stacks) {
        InventoryMenu menu = player.inventoryMenu;
        for (int index = 0; index < stacks.size(); index++) {
            menu.getSlot(InventoryMenu.CRAFT_SLOT_START + index)
                    .set(stacks.get(index).copy());
        }
        return menu.getSlot(InventoryMenu.RESULT_SLOT).getItem();
    }

    @GameTest
    public void aRecipeThatMakesAnUnlistedItemIsNotLoadedAndCannotBeCrafted(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        expect(
                helper,
                !loaded(server, "jungle_planks"),
                "the jungle planks recipe is loaded, but the world has no jungle");
        expect(
                helper,
                !loaded(server, "diamond_pickaxe"),
                "the diamond pickaxe recipe is loaded, but the world has no diamond");
        ServerPlayer player = MockPlayers.join(helper, "Crafter").player();

        ItemStack result = craftInHand(player, List.of(new ItemStack(Items.JUNGLE_LOG)));

        expect(helper, result.isEmpty(), "a jungle log in the grid offers %s, should offer nothing", result);
        helper.succeed();
    }

    @GameTest
    public void aRecipeThatNeedsAnUnlistedItemIsNotLoadedThoughItMakesAListedOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        expect(
                helper,
                ObtainableItems.isObtainable(new ItemStack(Items.STICK)),
                "sticks are listed (salvage crates drop them)");
        expect(
                helper,
                !loaded(server, "stick_from_bamboo_item"),
                "sticks from bamboo are loaded, but the world has no bamboo");
        helper.succeed();
    }

    @GameTest
    public void aTagIngredientWithOneListedMemberKeepsItsRecipe(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        expect(
                helper,
                loaded(server, "chest"),
                "the chest takes any planks and spruce planks are listed, so it is loaded");
        ServerPlayer player = MockPlayers.join(helper, "Carpenter").player();

        ItemStack result = craftInHand(player, List.of(new ItemStack(SurfaceBlocks.TIMBER_BEAM)));

        expect(
                helper,
                result.is(SurfaceBlocks.SALVAGE_TIMBER.asItem()) && result.getCount() == 4,
                "a timber beam in the grid offers %s, should offer 4 salvage timber",
                result);
        helper.succeed();
    }

    @GameTest
    public void everyRecipeOfOursIsLoaded(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<String> missing = server.reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.RECIPE)
                .listElementIds()
                .filter(key -> key.identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .filter(key -> server.getRecipeManager().byKey(key).isEmpty())
                .map(key -> key.identifier().toString())
                .sorted()
                .toList();
        expect(
                helper,
                missing.isEmpty(),
                "recipes of ours are not loaded, so an item they need is not listed: %s",
                missing);
        helper.succeed();
    }

    /**
     * A station on the list has a loaded recipe made at it (#2133): the smithing table was listed though the world
     * yields no smithing template, so its screen refused every combination.
     */
    @GameTest
    public void everyListedStationHasLoadedRecipes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ContextMap context = SlotDisplayContext.fromLevel(helper.getLevel());
        // Reads the loaded recipe manager, not the walk's Derivation.stations, so it checks the shipped tag on its own.
        Set<Item> named = new HashSet<>();
        Set<Item> working = new HashSet<>();
        server.reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.RECIPE)
                .listElements()
                .forEach(holder -> {
                    boolean loaded =
                            server.getRecipeManager().byKey(holder.key()).isPresent();
                    holder.value().display().stream()
                            .flatMap(display -> display.craftingStation().resolveForStacks(context).stream())
                            .map(ItemStack::getItem)
                            .forEach(station -> {
                                named.add(station);
                                if (loaded) {
                                    working.add(station);
                                }
                            });
                });
        Set<String> idle = named.stream()
                .filter(station -> ObtainableItems.isObtainable(new ItemStack(station)))
                .filter(station -> !working.contains(station))
                .map(ObtainableItemsTest::id)
                .collect(Collectors.toCollection(TreeSet::new));
        // Read from the registry, the left-out recipes included, so a reader that finds no smithing recipe is broken.
        expect(helper, named.contains(Items.SMITHING_TABLE), "no recipe names the smithing table as its station");
        expect(helper, idle.isEmpty(), "listed stations with no loaded recipe made at them: %s", idle);
        helper.succeed();
    }

    // ---------------------------------------------------------------- the drift gate

    /**
     * A layer structure site and the band of the level it stands in. The Prospector's wreck site holds its Note (N10),
     * which an ordinary wreck site does not, so a Note there is no sign it is unfinished.
     */
    private record Site(ServerLevel level, LayerChain.Band band, StructureSite site, boolean prospector) {}

    /**
     * The gate: the list is what the world yields, both ways. The layer structures are read as they generate, so the
     * chunks of one site of each kind (and the Prospector's) are forced first and polled under a wall-clock deadline
     * until they are loaded and each stands.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void theListIsWhatTheCampaignWorldYields(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos conduit = Colony.anchor(server, ColonyAnchor.CONDUIT)
                .orElseThrow(() -> failure(helper, "the colony was not built"));
        ServerLevel wrecks = TestLayers.level(helper, StructureKind.WRECK.layer());
        List<Site> sites = sites(helper, conduit, wrecks);
        // Loaded on the worker threads; a synchronous getChunk here would hold the server thread (#1016).
        for (Site site : sites) {
            for (var chunk : LayerStructuresTest.chunksOf(site.site())) {
                FarChunks.force(helper, site.level(), chunk.x(), chunk.z());
            }
        }
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            List<String> standing = notStanding(sites);
            if (!standing.isEmpty()) {
                deadline.await(
                        helper, wrecks, false, () -> String.format("the layer structures did not stand: %s", standing));
                return;
            }
            ServerLevel campaign = TestLayers.level(helper, 1);
            int deepest = LayerChain.campaignLayers(campaign).size();
            int colony = LayerChain.bandAt(server.overworld(), conduit.getY())
                    .map(LayerChain.Band::layer)
                    .orElseThrow(() -> failure(helper, "the Conduit at %s is in no band", conduit));
            List<Band> bands = new ArrayList<>();
            for (int layer = LayerChain.SURFACE; layer <= deepest; layer++) {
                bands.add(new Band());
            }
            Map<String, Set<String>> placers = new HashMap<>();
            sites.forEach(site -> siteContents(site, bands.get(site.band().layer())));
            worldgen(helper, server, campaign, bands, placers);
            placedBy(placers, "the colony", colonyBlocks(server));
            // Read off the ground, veins around it too: only what no feature places is the structure's.
            sites.forEach(site -> bands.get(site.band().layer()).blocks().stream()
                    .filter(block -> !placers.containsKey(
                            BuiltInRegistries.BLOCK.getKey(block).toString()))
                    .toList()
                    .forEach(block -> placedBy(placers, "a layer structure", Set.of(block))));
            bands.get(colony).blocks().addAll(colonyBlocks(server));
            bands.get(colony).blocks().add(ColonyBuilder.FILL);
            bands.get(colony).items().addAll(codeSources());
            // The node hands Lymphium to a pack that holds none (ConvoyNineTest); it drops nothing.
            bands.stream()
                    .filter(band -> band.blocks().contains(LayerBlocks.LYMPHIUM_NODE))
                    .forEach(band -> band.items().add(LayerItems.LYMPHIUM));
            // No feature places the Nervium: the server sets its node in layer 5's Halls (GreatListenerLairTest).
            bands.get(NERVIUM_LAYER).items().add(LayerItems.NERVIUM);
            placeTheRest(server, bands);
            Derivation derivation = new Derivation(helper, placers);
            for (int layer = LayerChain.SURFACE; layer <= deepest; layer++) {
                derivation.add(bands.get(layer), layer);
                derivation.close();
            }
            // The catalyst shop last: it is the paid way to a second restore, not where a crew finds the first.
            derivation.sell(shopCatalysts());
            Map<Item, Found> found = derivation.close();
            Map<String, Set<String>> byBand = new TreeMap<>();
            found.forEach((item, where) -> byBand.computeIfAbsent(
                            where.sold() ? "sold" : "layer " + where.layer(), ignored -> new TreeSet<>())
                    .add(id(item)));
            LOGGER.info("[obtainable] every source of what sells: {}", derivation.sources());
            List<String> uncounted = new ArrayList<>(Sources.problems(derivation.sources()));
            uncounted.addAll(Sources.unseen(derivation.sources().keySet()));
            expect(helper, uncounted.isEmpty(), "%s", String.join("\n", uncounted));
            LOGGER.info("[obtainable] each item by the band it is first found in: {}", byBand);
            Set<Item> derived = found.keySet();
            compare(helper, derived);
            auditOurs(helper, derived);
            auditNeeded(helper, server, derived);
            List<String> idle = stationFindings(derivation.idleStations());
            expect(helper, idle.isEmpty(), "%s", idle);
            auditDepthTags(helper, server, found);
            auditLayers(
                    helper,
                    found,
                    layerCosts(
                            helper, server, colony, StructureKind.WRECK.layer(), HangarTuning.DEFAULT.restoreCosts()));
            helper.succeed();
        });
    }

    // ---------------------------------------------------------------- the layer order (#1856)

    /**
     * What the world holds in one band of the chain: the blocks it is made of, the creatures that live there, the loot
     * tables of the containers its structures stand with, and what our code hands out there.
     */
    private record Band(
            Set<Block> blocks, Set<EntityType<?>> creatures, Set<ResourceKey<LootTable>> tables, Set<Item> items) {
        Band() {
            this(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
        }
    }

    /**
     * Where the walk first reached an item: the band, and how. {@code sold} marks an item only the repair station's
     * catalyst shop yields, which the walk adds after every band, so its band sorts past the deepest.
     */
    private record Found(int layer, boolean sold, String how) {
        String where() {
            return sold ? how : "layer " + layer + " (" + how + ")";
        }
    }

    /** A cost the game asks for: what asks, the band it asks in, and the items that pay it, any one of them. */
    private record Cost(String what, int layer, List<Item> anyOf) {}

    /**
     * Costs that may take an item from deeper than where they are asked, keyed {@code "<cost> | <item id>"}, each with
     * why a crew can wait for it. None today.
     */
    private static final Map<String, String> DEEP_COSTS = Map.of();

    /**
     * The catalogue's two depth tags match the world (#2261): every item a recipe makes or takes (so the catalogue
     * could name it) that the world first yields in layer 1 is in {@link ObtainableItems#CATALOGUE_LAYER_1}, one first
     * yielded below it is in {@link ObtainableItems#CATALOGUE_UNNAMED}, and nothing else is in either.
     */
    private static void auditDepthTags(GameTestHelper helper, MinecraftServer server, Map<Item, Found> found) {
        Set<Item> nameable =
                new HashSet<>(RecipeUnlocksPayload.of(server).unlockers().keySet());
        ContextMap context = SlotDisplayContext.fromLevel(server.overworld());
        server.getRecipeManager()
                .getLearnableRecipes()
                .forEach(holder -> holder.value().placementInfo().ingredients().stream()
                        .flatMap(ingredient -> ingredient.display().resolveForStacks(context).stream())
                        .forEach(stack -> nameable.add(stack.getItem())));
        List<String> wrong = new ArrayList<>();
        for (TagKey<Item> tag : List.of(ObtainableItems.CATALOGUE_LAYER_1, ObtainableItems.CATALOGUE_UNNAMED)) {
            boolean layerOne = tag.equals(ObtainableItems.CATALOGUE_LAYER_1);
            BuiltInRegistries.ITEM.stream().forEach(item -> {
                Found where = nameable.contains(item) ? found.get(item) : null;
                boolean belongs = where != null && (layerOne ? where.layer() == 1 : where.layer() > 1);
                if (belongs != new ItemStack(item).is(tag)) {
                    wrong.add((belongs ? "add " : "remove ") + id(item) + " in "
                            + tag.location().getPath());
                }
            });
        }
        expect(
                helper,
                wrong.isEmpty(),
                "the parts catalogue sorts what it names by depth, from data/deepcharter/tags/item/<tag>.json, which"
                        + " does not match what the world yields; edit the files: %s",
                wrong);
    }

    /**
     * Every cost is paid from what the world yields at or above the band that asks for it ({@link #layerCosts}),
     * unless {@link #DEEP_COSTS} excuses it.
     */
    private static void auditLayers(GameTestHelper helper, Map<Item, Found> found, List<Cost> costs) {
        List<String> deep = layerFindings(costs, found, DEEP_COSTS);
        expect(
                helper,
                deep.isEmpty(),
                "costs ask for items from deeper than where they are asked: %s. Give the item a source at or above the"
                        + " asking layer, ask for it deeper, or name the cost and item in DEEP_COSTS with why",
                deep);
    }

    /**
     * The costs the game asks for and the band each is asked in: the town's gate fuse, the hangar's Mole and a
     * pod's fuel at the colony; a handbook step at the deepest layer a step before it opened ({@link
     * HandbookTriggers#OPENS_LAYER}); and each catalyst of {@code restores} at the layer its chassis is first met in,
     * layer 1 at the shallowest, since a restore follows a wreck and a pod wrecks in the dig. A recipe's ingredients
     * are no cost here: {@link #auditNeeded} checks them for a source, not for a layer, and the item a cost asks for
     * is found at the band its own recipe allows.
     */
    private static List<Cost> layerCosts(
            GameTestHelper helper,
            MinecraftServer server,
            int colony,
            int prospectorLayer,
            Map<String, HangarTuning.RestoreCost> restores) {
        List<Cost> costs = new ArrayList<>();
        costs.add(new Cost("powering the town", colony, List.of(TownFuse.ITEM)));
        costs.add(new Cost("a pod's fuel", colony, shippedFuels(server)));
        int reached = colony;
        Set<Identifier> steps = new HashSet<>();
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server)) {
            if (!chapter.key().identifier().getNamespace().equals(DeepCharter.MOD_ID)) {
                continue;
            }
            for (HandbookChapter.Entry entry : chapter.value().directives()) {
                steps.add(entry.id());
                for (HandbookChapter.TargetSlot slot : entry.targets()) {
                    costs.add(new Cost("step " + entry.id(), reached, slot.items()));
                }
                reached = Math.max(reached, HandbookTriggers.OPENS_LAYER.getOrDefault(entry.id(), reached));
            }
        }
        Set<Identifier> unknownSteps = new TreeSet<>(HandbookTriggers.OPENS_LAYER.keySet());
        unknownSteps.removeAll(steps);
        expect(helper, unknownSteps.isEmpty(), "OPENS_LAYER names steps no chapter holds: %s", unknownSteps);
        // Where each chassis is first met: the hangar console issues a Mole in the colony, a Prospector lies wrecked
        // at its site, the Badger at its shrine in the Quiet, and a Hauler at the head of Convoy Nine.
        Map<String, Integer> met = Map.of(
                Chassis.MOLE.id(),
                colony,
                Chassis.PROSPECTOR.id(),
                prospectorLayer,
                Chassis.BADGER.id(),
                BadgerShrine.LAYER,
                Chassis.HAULER.id(),
                ConvoyNine.LAYER);
        restores.forEach((chassis, cost) -> cost.rare().ifPresent(rare -> {
            Integer layer = met.get(chassis);
            expect(
                    helper,
                    layer != null,
                    "a %s restore takes a catalyst, and this audit knows not where it is met",
                    chassis);
            costs.add(new Cost(
                    "the " + chassis + " restore",
                    Math.max(Objects.requireNonNull(layer), LayerChain.SURFACE + 1),
                    List.of(rare.item())));
        }));
        return costs;
    }

    /**
     * Each cost whose shallowest source lies deeper than the band that asks for it, naming the item, the asking band
     * and the source; each cost no band yields at all; and each entry of {@code allowed} that excuses no such cost.
     */
    private static List<String> layerFindings(List<Cost> costs, Map<Item, Found> found, Map<String, String> allowed) {
        List<String> findings = new ArrayList<>();
        Set<String> excused = new HashSet<>();
        for (Cost cost : costs) {
            Optional<Map.Entry<Item, Found>> best = found.entrySet().stream()
                    .filter(entry -> cost.anyOf().contains(entry.getKey()))
                    .min(Comparator.comparingInt(entry -> entry.getValue().layer()));
            if (best.isEmpty()) {
                findings.add(String.format(
                        "%s asks for %s at layer %d, and no band yields it",
                        cost.what(),
                        cost.anyOf().stream().map(ObtainableItemsTest::id).toList(),
                        cost.layer()));
                continue;
            }
            if (best.get().getValue().layer() <= cost.layer()) {
                continue;
            }
            String key = cost.what() + " | " + id(best.get().getKey());
            if (allowed.containsKey(key)) {
                excused.add(key);
                continue;
            }
            findings.add(String.format(
                    "%s asks for %s at layer %d, and its shallowest source is %s",
                    cost.what(),
                    id(best.get().getKey()),
                    cost.layer(),
                    best.get().getValue().where()));
        }
        allowed.keySet().stream()
                .filter(key -> !excused.contains(key))
                .sorted()
                .forEach(key -> findings.add("DEEP_COSTS excuses " + key + ", which asks for nothing deeper"));
        return findings;
    }

    /**
     * The gate's wiring, on a world where everything is found at the surface but a planted few: a layer 2 catalyst on
     * the Mole's restore, the gate fuse and every fuel found only in layer 1, a slag brick (asked in
     * chapter 7, after a Mole opens layer 1) found only in layer 2, and a tow cable (asked after the breach) found in
     * layer 2, which passes. Each cost fails naming its item, the asking layer and the source.
     */
    @GameTest
    public void eachCostIsAskedAtItsBandAndFailsOnASourceBelowIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Item cicatrium = OreRegistry.item(OreType.CICATRIUM);
        Map<String, HangarTuning.RestoreCost> restores = new HashMap<>(HangarTuning.DEFAULT.restoreCosts());
        restores.put(
                Chassis.MOLE.id(),
                new HangarTuning.RestoreCost(
                        100, Optional.of(new HangarTuning.Catalyst(OreType.CICATRIUM, 1, 3_000)), Optional.empty()));
        Item fuse = TownFuse.ITEM;
        Item brick = SlagBrick.item();
        Map<Item, Integer> planted = new HashMap<>(Map.of(cicatrium, 2, fuse, 1, brick, 2));
        planted.put(
                BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_cable")), 2);
        shippedFuels(server).forEach(fuel -> planted.put(fuel, 1));
        Map<Item, Found> found = new LinkedHashMap<>();
        BuiltInRegistries.ITEM.forEach(item ->
                found.put(item, new Found(planted.getOrDefault(item, LayerChain.SURFACE), false, "planted")));

        List<String> deep = layerFindings(layerCosts(helper, server, LayerChain.SURFACE, 2, restores), found, Map.of());

        List<String> expected = List.of(
                "powering the town asks for " + id(fuse)
                        + " at layer 0, and its shallowest source is layer 1 (planted)",
                "step deepcharter:handbook/staying_safe/fuse_brick asks for " + id(brick) + " at layer 1, and its"
                        + " shallowest source is layer 2 (planted)",
                "the mole restore asks for deepcharter:cicatrium at layer 1, and its shallowest source is layer 2"
                        + " (planted)");
        List<String> fuel = deep.stream()
                .filter(line -> line.startsWith("a pod's fuel asks for "))
                .toList();
        List<String> rest = deep.stream().filter(line -> !fuel.contains(line)).toList();
        expect(helper, rest.equals(expected), "the planted costs read %s, should read %s", rest, expected);
        expect(
                helper,
                fuel.size() == 1
                        && fuel.getFirst().endsWith(" at layer 0, and its shallowest source is layer 1 (planted)"),
                "fuel found only in layer 1 reads %s",
                fuel);
        helper.succeed();
    }

    @GameTest
    public void aCostNoBandYieldsAndAStaleExcuseBothFail(GameTestHelper helper) {
        Item cicatrium = OreRegistry.item(OreType.CICATRIUM);
        Cost restore = new Cost("the mole restore", 1, List.of(cicatrium));

        List<String> unyielded = layerFindings(List.of(restore), Map.of(), Map.of());
        List<String> stale = layerFindings(
                List.of(restore),
                Map.of(cicatrium, new Found(1, false, "breaking deepcharter:cicatrium_ore")),
                Map.of("the mole restore | deepcharter:cicatrium", "planted"));

        expect(
                helper,
                unyielded.equals(
                        List.of("the mole restore asks for [deepcharter:cicatrium] at layer 1, and no band yields it")),
                "a cost no band yields reads %s",
                unyielded);
        expect(
                helper,
                stale.equals(List.of("DEEP_COSTS excuses the mole restore | deepcharter:cicatrium, which asks for"
                        + " nothing deeper")),
                "an excuse for a cost that passes reads %s",
                stale);
        helper.succeed();
    }

    /**
     * A station the world yields (a structure's block, a hand-out) that no recipe made at it can be fed is a dead
     * screen (#2133), so the gate names it.
     */
    private static List<String> stationFindings(Set<String> idle) {
        return idle.isEmpty()
                ? List.of()
                : List.of(String.format(
                        "the world yields stations no recipe made at them can be fed, so each screen refuses"
                                + " everything (#2133): %s. Give each a recipe the world feeds, or take its block out"
                                + " of the world",
                        idle));
    }

    /**
     * A planted smithing table, handed out beside an oak log, is a station the walk finds with no feedable recipe, so
     * the gate names it; the crafting table the log leads to has work and is not named.
     */
    @GameTest
    public void aStationTheWorldYieldsWithNoFeedableRecipeFails(GameTestHelper helper) {
        Band band = new Band();
        band.items().addAll(List.of(Items.SMITHING_TABLE, Items.OAK_LOG));
        Derivation derivation = new Derivation(helper, Map.of());
        derivation.add(band, LayerChain.SURFACE);
        Map<Item, Found> found = derivation.close();

        List<String> findings = stationFindings(derivation.idleStations());

        expect(
                helper,
                found.containsKey(Items.CRAFTING_TABLE),
                "an oak log leads to no crafting table, so the walk read no recipe");
        expect(
                helper,
                findings.equals(List.of("the world yields stations no recipe made at them can be fed, so each screen"
                        + " refuses everything (#2133): [minecraft:smithing_table]. Give each a recipe the world"
                        + " feeds, or take its block out of the world")),
                "a planted smithing table reads %s",
                findings);
        helper.succeed();
    }

    /** One site of each layer structure kind, and the Prospector's. */
    private static List<Site> sites(GameTestHelper helper, BlockPos conduit, ServerLevel wrecks) {
        List<Site> sites = new ArrayList<>();
        for (int layer = 1; layer <= 2; layer++) {
            ServerLevel level = TestLayers.level(helper, layer);
            LayerChain.Band band = TestLayers.band(level, layer);
            for (StructureKind kind : StructureKind.inLayer(layer)) {
                sites.add(new Site(
                        level,
                        band,
                        StructureSite.in(level.getSeed(), kind, band.minY(), band.height(), CELL, CELL, conduit),
                        false));
            }
        }
        Optional<StructureSite> prospector = LayerStructures.prospector(wrecks);
        expect(helper, prospector.isPresent(), "the layer of wrecks has no Prospector site");
        sites.add(
                new Site(wrecks, TestLayers.band(wrecks, StructureKind.WRECK.layer()), prospector.orElseThrow(), true));
        return sites;
    }

    /** What keeps each site from standing yet; empty once every one stands. */
    private static List<String> notStanding(List<Site> sites) {
        List<String> standing = new ArrayList<>();
        for (Site site : sites) {
            if (!LayerStructuresTest.loaded(site.level(), site.site())) {
                standing.add(site.site().kind() + " not loaded yet");
                continue;
            }
            List<String> unmet = LayerStructuresTest.unmet(
                    site.level(),
                    site.band().minY(),
                    site.band().height(),
                    site.site(),
                    LayerStructuresTest.census(site.level(), site.site()));
            if (site.prospector()) {
                unmet = unmet.stream().filter(line -> !line.startsWith("Notes")).toList();
            }
            if (!unmet.isEmpty()) {
                standing.add(site.site().kind() + " " + unmet);
            }
        }
        return standing;
    }

    private static void compare(GameTestHelper helper, Set<Item> derived) {
        Set<String> yielded = derived.stream()
                .filter(ObtainableItemsTest::isVanilla)
                .filter(item -> item != Items.AIR)
                .map(ObtainableItemsTest::id)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> listed = new TreeSet<>();
        BuiltInRegistries.ITEM.getTagOrEmpty(ObtainableItems.LISTED).forEach(holder -> listed.add(id(holder.value())));
        Set<String> unlisted = new TreeSet<>(yielded);
        unlisted.removeAll(listed);
        Set<String> unyielded = new TreeSet<>(listed);
        unyielded.removeAll(yielded);
        if (!unlisted.isEmpty() || !unyielded.isEmpty()) {
            LOGGER.info("[obtainable] the world yields {} vanilla items: {}", yielded.size(), yielded);
            throw failure(
                    helper,
                    "data/%s/%s drifted from what the campaign world yields. Add %s; remove %s",
                    LIST_FILE.getNamespace(),
                    LIST_FILE.getPath(),
                    unlisted,
                    unyielded);
        }
    }

    // ---------------------------------------------------------------- the craftability audit (#1603)

    private static final String FIXTURE = "a Company fixture: it stands in the colony, an outpost or a layer structure"
            + " and has no loot table, so breaking it gives nothing";
    private static final String ORE_BLOCK = "an ore block: it breaks to its ore, and the world has no silk touch";
    private static final String GROUND = "ground or a hazard the dig clears: it breaks to nothing";

    /**
     * The items of ours the world never yields on purpose, each with why. One the walk reaches, or one a recipe, step
     * or terminal asks for, fails the audit: a stale entry hides nothing, and a needed item cannot be written off here.
     */
    private static final Map<String, String> UNOBTAINABLE = unobtainable();

    private static Map<String, String> unobtainable() {
        Map<String, String> why = new TreeMap<>();
        for (String fixture : List.of(
                "brace",
                "brass_trim",
                "breaker",
                "cable",
                "canteen",
                "company_lamp",
                "concrete_footing",
                "conduit",
                "contract_terminal",
                "enamel_sign",
                "floodlight",
                "fuel_pump",
                "furnace_hatch",
                "fuse_rack",
                "gauge_panel",
                "grating",
                "hauler_locker",
                "hoist_house",
                "hangar_console",
                "hazard_band",
                "lume_band",
                "lattice_girder",
                "mine_track",
                "ore_car",
                "ore_processor",
                "pipe",
                "pipe_brass",
                "pipe_brass_joint",
                "railing",
                "records_board",
                "repair_station",
                "company_store",
                "shutter",
                "riveted_plate",
                "riveted_plate_red",
                "steel_beam",
                "steel_ladder",
                "upgrade_terminal",
                "wall_lamp",
                "window_glass")) {
            why.put(fixture, FIXTURE);
        }
        for (String ore : List.of(
                "bronzium_ore",
                "cicatrium_ore",
                "claim_tools_find",
                "cobaltium_ore",
                "colony_relics_find",
                "einsteinium_ore",
                "fermium_ore",
                "fossils_find",
                "goldium_ore",
                "ironium_ore",
                "lawrencium_ore",
                "emerald_ore",
                "ruby_ore",
                "rutherfordium_ore",
                "dubnium_ore",
                "mendelevium_ore",
                "nobelium_ore",
                "platinium_ore",
                "silverium_ore")) {
            why.put(ore, ORE_BLOCK);
        }
        for (String ground : List.of("breach_crust", "grained_crust", "company_rock", "gas_pocket", "overgrowth")) {
            why.put(ground, GROUND);
        }
        why.put(
                "buried_scrap",
                "buried scrap (#1959): it breaks to scrap iron or scrap copper, and the world has no silk touch");
        why.put("great_stalk", "a giant fungus trunk: it breaks to fungal stalk");
        why.put("great_stalk_cap", "a giant fungus cap: it breaks to fungal stalk");
        why.put("note", "a Note is read where it lies (N01 to N10) and has no loot table");
        // No recipe makes these units since tier 1 is sold (#2195) and no crate holds them. The items stay, so one a
        // player already holds still fits.
        for (ComponentTrack track : List.of(
                ComponentTrack.BRACE,
                ComponentTrack.CONSOLE,
                ComponentTrack.COOLANT,
                ComponentTrack.HEAT_SHIELD,
                ComponentTrack.LIGHTS,
                ComponentTrack.LINER,
                ComponentTrack.LOCATOR,
                ComponentTrack.RADIATOR,
                ComponentTrack.SOUNDER,
                ComponentTrack.SPOIL_HOPPER)) {
            why.put(track.id() + "_unit", "retired: tier 1 is sold at the upgrade terminal (#2195)");
        }
        why.put("salvage_heap", "a broken store's leftovers: breaking it drops its contents, never the heap");
        why.put("cave_crate", "a deep crate (#1653): breaking it rolls its layer's crate table, never the crate");
        return Map.copyOf(why);
    }

    /**
     * What our code hands a player in the colony outside any loot table or recipe, each read from the terminal that
     * hands it out, so a sale that is no longer registered stops counting: the consumables their terminal has a buy
     * row for, the parts the upgrade terminal sells, the crates the ore processor presses from spoil and the slag brick
     * it fuses from it, the handbook each player is given on join ({@code HandbookCoreTest.theHandbookIsIssuedOnJoin}),
     * and the find sets' reward units. The restore catalysts the repair station sells are {@link #shopCatalysts}.
     */
    private static Set<Item> codeSources() {
        Set<Item> items = new LinkedHashSet<>();
        for (Consumable consumable : Consumable.values()) {
            TerminalType counter = consumable.counter();
            if (TerminalActions.registered(counter).contains(RepairStation.BUY)
                    && TerminalWares.of(counter).stream()
                            .anyMatch(ware -> ware.action().equals(RepairStation.BUY)
                                    && ware.id().equals(RepairStation.ware(consumable)))) {
                items.add(BuiltInRegistries.ITEM.getValue(consumable.itemId()));
            }
        }
        // The upgrade terminal sells each building's fuse (BuildingTest).
        if (TerminalActions.registered(TerminalTypes.UPGRADE_TERMINAL).contains(FuseSale.BUY)) {
            for (Building building : Building.values()) {
                items.add(building.fuse());
            }
        }
        if (TerminalActions.registered(TerminalTypes.UPGRADE_TERMINAL).contains(UpgradeTerminal.BUY)) {
            for (ComponentTrack track : ComponentTrack.values()) {
                // The terminal sells every tier of every track but a find set's reward (#2195).
                if (track.source() == ComponentTrack.Source.SOLD) {
                    items.add(ComponentItems.item(track));
                }
            }
        }
        if (TerminalActions.registered(TerminalTypes.ORE_PROCESSOR).contains(OreProcessor.PRESS_CRATES)) {
            items.add(SurfaceBlocks.SALVAGE_CRATE.asItem());
        }
        if (TerminalActions.registered(TerminalTypes.ORE_PROCESSOR).contains(OreProcessor.FUSE_SPOIL)) {
            items.add(SlagBrick.item());
        }
        items.add(HandbookRegistry.HANDBOOK);
        if (TerminalActions.registered(PadRegistry.HOIST_HOUSE).contains(PadTerminals.BUY_PLATE)) {
            items.add(PadRegistry.PLATE_ITEM);
        }
        // The fuse box by the west gate hands one out while the town has no power (TownPowerTest).
        items.add(TownFuse.ITEM);
        // The hauler's toolbox on the Haul Road hands one to each player (HaulRoadTest).
        items.add(FuelRegistry.FUEL_CAN);
        // A building's fuse turns up in the dig (FuseFindsTest).
        for (Building building : Building.values()) {
            if (FuseFinds.where(building).isPresent()) {
                items.add(building.fuse());
            }
        }
        // The find sets' reward units (#1878): the first colony's vault hands the strongbox, the whole fossil set's
        // plinth the sensor (FindSetsTest).
        items.add(PartUnits.unit(ComponentTrack.STRONGBOX));
        items.add(PartUnits.unit(ComponentTrack.FOSSIL_SENSOR));
        return items;
    }

    /** The restore catalysts the repair station has a buy row for. */
    private static Set<Item> shopCatalysts() {
        Set<Item> items = new LinkedHashSet<>();
        Set<String> catalystRows = catalystRows();
        for (HangarTuning.Catalyst catalyst : HangarTuning.DEFAULT.catalysts()) {
            if (catalystRows.contains(CatalystShop.ware(catalyst))) {
                items.add(OreRegistry.item(catalyst.ore()));
            }
        }
        return items;
    }

    /** The ware ids of the catalyst rows the repair station has, while its catalyst shop is registered. */
    private static Set<String> catalystRows() {
        Set<String> rows = new HashSet<>();
        if (TerminalActions.registered(TerminalTypes.REPAIR_STATION).contains(CatalystShop.BUY_CATALYST)) {
            TerminalWares.of(TerminalTypes.REPAIR_STATION).stream()
                    .filter(ware -> ware.action().equals(CatalystShop.BUY_CATALYST))
                    .forEach(ware -> rows.add(ware.id()));
        }
        return rows;
    }

    /** Every item of ours is reached or written off in {@link #UNOBTAINABLE}, and no entry there is reached. */
    private static void auditOurs(GameTestHelper helper, Set<Item> derived) {
        Set<String> unreached = new TreeSet<>();
        Set<String> stale = new TreeSet<>();
        Set<String> ours = new TreeSet<>();
        BuiltInRegistries.ITEM.listElements().forEach(holder -> {
            Identifier key = holder.key().identifier();
            if (!key.getNamespace().equals(DeepCharter.MOD_ID)) {
                return;
            }
            ours.add(key.getPath());
            boolean written = UNOBTAINABLE.containsKey(key.getPath());
            if (derived.contains(holder.value()) && written) {
                stale.add(key.getPath());
            } else if (!derived.contains(holder.value()) && !written) {
                unreached.add(key.getPath());
            }
        });
        Set<String> unknown = new TreeSet<>(UNOBTAINABLE.keySet());
        unknown.removeAll(ours);
        expect(
                helper,
                unreached.isEmpty(),
                "items of ours have no source in the campaign world (no drop, sale, hand-out or recipe from what it"
                        + " yields): %s. Give each a source or a recipe, or name it in UNOBTAINABLE with why",
                unreached);
        expect(helper, stale.isEmpty(), "UNOBTAINABLE names items the world does yield; remove %s", stale);
        expect(helper, unknown.isEmpty(), "UNOBTAINABLE names items that do not exist: %s", unknown);
    }

    /**
     * Every ingredient of a recipe of ours, every slot of a handbook step, every pod fuel and the hangar's restore
     * catalyst has an item the world yields: a tag or a choice needs one, not all. A recipe of ours with no ingredient
     * to read (a special one) fails too, since it would pass here unread.
     */
    private static void auditNeeded(GameTestHelper helper, MinecraftServer server, Set<Item> derived) {
        ContextMap context = SlotDisplayContext.fromLevel(helper.getLevel());
        Set<String> dead = new TreeSet<>();
        Set<String> unread = new TreeSet<>();
        server.reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.RECIPE)
                .listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .forEach(holder -> {
                    List<Ingredient> ingredients =
                            holder.value().placementInfo().ingredients();
                    if (holder.value().isSpecial() || ingredients.isEmpty()) {
                        unread.add(holder.key().identifier().toString());
                    }
                    for (Ingredient ingredient : ingredients) {
                        List<ItemStack> accepted = ingredient.display().resolveForStacks(context);
                        if (accepted.stream().noneMatch(stack -> derived.contains(stack.getItem()))) {
                            dead.add("recipe " + holder.key().identifier() + " takes "
                                    + accepted.stream()
                                            .map(stack -> id(stack.getItem()))
                                            .toList());
                        }
                    }
                });
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server)) {
            for (HandbookChapter.Entry entry : chapter.value().directives()) {
                for (HandbookChapter.TargetSlot slot : entry.targets()) {
                    if (slot.items().stream().noneMatch(derived::contains)) {
                        dead.add("step " + entry.id() + " asks for "
                                + slot.items().stream()
                                        .map(ObtainableItemsTest::id)
                                        .toList());
                    }
                }
            }
        }
        List<Item> fuels = shippedFuels(server);
        expect(helper, !fuels.isEmpty(), "the mod's own %s lists no fuel, so this audit read the wrong pack", FUEL_TAG);
        for (Item fuel : fuels) {
            if (!derived.contains(fuel)) {
                dead.add("a pod burns " + id(fuel));
            }
        }
        // Every restore catalyst (the Prospector's Einsteinium, #1679) is obtainable, and the repair station sells it,
        // so a second restore or a sold locker never locks a crew out. The derived set counts the shop as a source, so
        // this is not a check of world yield: LootTableDropsTest covers the locker's one, and the ore tables the veins.
        Set<String> shopRows = catalystRows();
        for (HangarTuning.Catalyst catalyst : HangarTuning.DEFAULT.catalysts()) {
            Item ore = OreRegistry.item(catalyst.ore());
            if (!derived.contains(ore)) {
                dead.add("the hangar's restore takes " + id(ore));
            }
            if (!shopRows.contains(CatalystShop.ware(catalyst))) {
                dead.add("the repair station sells no " + id(ore) + ", which the hangar's restore takes");
            }
        }
        expect(helper, unread.isEmpty(), "recipes of ours list no ingredient for this audit to read: %s", unread);
        expect(helper, dead.isEmpty(), "these ask for items the campaign world never yields: %s", dead);
    }

    private static final Identifier FUEL_TAG = Identifier.fromNamespaceAndPath(
            DeepCharter.MOD_ID, "tags/item/" + PodFuelItems.TAG.location().getPath() + ".json");

    /**
     * The fuels the mod's own pack tags, read from its file: the test pack adds fuels the campaign never yields
     * (blaze rods, flint, feathers) for the fuel tests, and those are not the campaign's.
     */
    private static List<Item> shippedFuels(MinecraftServer server) {
        List<Item> fuels = new ArrayList<>();
        for (Resource resource : server.getResourceManager().getResourceStack(FUEL_TAG)) {
            if (!resource.sourcePackId().equals(DeepCharter.MOD_ID)) {
                continue;
            }
            try (var reader = resource.openAsReader()) {
                JsonParser.parseReader(reader)
                        .getAsJsonObject()
                        .getAsJsonArray("values")
                        .forEach(value -> BuiltInRegistries.ITEM
                                .getOptional(Identifier.parse(value.getAsString()))
                                .ifPresent(fuels::add));
            } catch (IOException e) {
                throw new UncheckedIOException("reading " + FUEL_TAG, e);
            }
        }
        return fuels;
    }

    /** Every block in the site's bounds now, and the loot table of each container there that has one, into its band. */
    private static void siteContents(Site site, Band band) {
        BoundingBox box = site.site().bounds();
        for (BlockPos pos :
                BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            band.blocks().add(site.level().getBlockState(pos).getBlock());
            if (site.level().getBlockEntity(pos) instanceof RandomizableContainer container
                    && container.getLootTable() != null) {
                band.tables().add(container.getLootTable());
            }
        }
    }

    /** Notes that {@code placer} puts {@code blocks} in the world. */
    private static void placedBy(Map<String, Set<String>> placers, String placer, Set<Block> blocks) {
        blocks.forEach(block -> placers.computeIfAbsent(
                        BuiltInRegistries.BLOCK.getKey(block).toString(), ignored -> new TreeSet<>())
                .add(placer));
    }

    /**
     * What the walk cannot place in a band, in the deepest one, where it can hide no dead end: a block of ours that no
     * structure, feature or material rule names (our code places it, or a player does), a creature of ours (our code
     * spawns it), and a loot table of ours that no block, creature or container names (another table names it, or
     * nothing does). Logged, so a source that belongs shallower can be taught.
     */
    private static void placeTheRest(MinecraftServer server, List<Band> bands) {
        Band deepest = bands.getLast();
        Set<Block> placed = new HashSet<>();
        Set<ResourceKey<LootTable>> named = new HashSet<>();
        bands.forEach(band -> {
            placed.addAll(band.blocks());
            named.addAll(band.tables());
        });
        Set<String> unplaced = new TreeSet<>();
        BuiltInRegistries.BLOCK
                .listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .filter(holder -> !placed.contains(holder.value()))
                .forEach(holder -> {
                    deepest.blocks().add(holder.value());
                    unplaced.add(holder.key().identifier().getPath());
                });
        BuiltInRegistries.ENTITY_TYPE
                .listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .forEach(holder -> deepest.creatures().add(holder.value()));
        BuiltInRegistries.BLOCK.forEach(block -> block.getLootTable().ifPresent(named::add));
        BuiltInRegistries.ENTITY_TYPE.forEach(type -> type.getDefaultLootTable().ifPresent(named::add));
        Set<String> loose = new TreeSet<>();
        server.reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.LOOT_TABLE)
                .listElementIds()
                .filter(key -> key.identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .filter(key -> !named.contains(key))
                .forEach(key -> {
                    deepest.tables().add(key);
                    loose.add(key.identifier().toString());
                });
        LOGGER.info("[obtainable] counted at the deepest band: blocks {}, tables {}", unplaced, loose);
    }

    /**
     * The blocks a feature type of ours places that its config does not name, by type: a Java feature hardcodes them,
     * so encoding its config shows nothing. A type of ours whose config names no block must be here, or the derivation
     * fails. A block of ours left out counts in the deepest band ({@link #placeTheRest}), so one placed shallower is
     * listed for its band.
     */
    private static final Map<String, List<Block>> UNNAMED_BLOCKS = Map.ofEntries(
            Map.entry("deepcharter:claim_shaft", ClaimShaftFeature.VANILLA_PLACED),
            // Turns breach crust into grained crust, under the layers only.
            Map.entry("deepcharter:grained_crust_pass", List.of(LayerBlocks.GRAINED_CRUST)),
            // Grows giants of our own blocks only (parasols, spires, great stalks), in the deepest layer's biomes.
            Map.entry("deepcharter:giant_fungus", List.of()),
            // Carves a crate cave and sets our deep crates on its floor (#1653), in every layer.
            Map.entry("deepcharter:crate_cave", List.of(LayerBlocks.CAVE_CRATE)),
            // The Badger's shrine (#2164), once in layer 3's Quiet: the kneeling shapes, the prayer cards, the
            // glowcaps and the offering of the restore's catalyst ore.
            Map.entry(
                    "deepcharter:badger_shrine",
                    List.of(
                            LayerBlocks.KNEELING_SHAPE,
                            LayerBlocks.PRAYER_CARD,
                            LayerBlocks.GLOWCAP,
                            BadgerShrine.offering().getBlock())),
            // The Lattice's crystal (#2563), in layer 5 only.
            Map.entry(
                    "deepcharter:geodes",
                    List.of(LayerBlocks.CHALCEDONY, LayerBlocks.LATTICE_CRYSTAL, LayerBlocks.CRYSTAL_CLUSTER)),
            Map.entry("deepcharter:crystal_spires", List.of(LayerBlocks.LATTICE_CRYSTAL, LayerBlocks.CRYSTAL_CLUSTER)),
            Map.entry("deepcharter:crystal_threads", List.of(LayerBlocks.CRYSTAL_THREAD)),
            // The Magma Belt's pillars (#2717), in layer 6 only.
            Map.entry("deepcharter:still_rivers", List.of(LayerBlocks.ARTERY, ColonyKit.PIPE, ColonyKit.PIPE_BRASS)),
            Map.entry("deepcharter:lava_blisters", List.of()),
            // The Ossuary's places (#2813), in layer 7 only.
            Map.entry("deepcharter:rib_vaults", List.of(LayerBlocks.VAULT_BONE)),
            Map.entry(
                    "deepcharter:old_furnaces",
                    List.of(LayerBlocks.COLD_BRONZE, LayerBlocks.MASK_HEAP, LayerBlocks.HEARTH_SOOT)),
            Map.entry("deepcharter:watching_wall", List.of(LayerBlocks.WATCHING_EYE, LayerBlocks.PHOSPHORITE)),
            Map.entry("deepcharter:survey_bay", List.of(LayerBlocks.PHOSPHORITE, LayerBlocks.VAULT_BONE)),
            // The gate hall and its booths, of layer rock and the colony's kit.
            Map.entry(
                    "deepcharter:checkpoint",
                    List.of(
                            LayerBlocks.SCORIA,
                            ColonyKit.HAZARD_BAND,
                            ColonyKit.CONCRETE_FOOTING,
                            ColonyKit.RIVETED_PLATE,
                            ColonyKit.RIVETED_PLATE_RED,
                            ColonyKit.WALL_LAMP,
                            ColonyKit.WINDOW_GLASS,
                            ColonyKit.ENAMEL_SIGN,
                            ColonyKit.FLOODLIGHT)),
            // Convoy Nine (#2550), once on layer 4's Drowned Road, and the node under its head in the Basin.
            Map.entry(
                    "deepcharter:convoy_nine",
                    List.of(LayerBlocks.DROWNED_POD, HandbookRegistry.NOTE, LayerBlocks.SILTSTONE, Blocks.LIGHT)),
            Map.entry("deepcharter:lymphium_node", List.of(LayerBlocks.LYMPHIUM_NODE, LayerBlocks.SILTSTONE)));

    /**
     * The blocks the campaign world's data names, each into the band it stands in: the blocks of its material rule by
     * the Ys the rule's conditions allow them ({@link RuleRegions}), and the features and carvers of every biome of
     * ours, encoded as data and read for every string that names a block, in the band of the biome. The creatures a
     * biome spawns go into its band too. A biome of ours in no band of the campaign's biome source (the unbuilt rock
     * below the layers) counts in the deepest. Fails when a vanilla structure may generate in one of our biomes, since
     * its pieces are not walked here.
     */
    private static void worldgen(
            GameTestHelper helper,
            MinecraftServer server,
            ServerLevel campaign,
            List<Band> bands,
            Map<String, Set<String>> placers) {
        HolderLookup.Provider registries = server.registryAccess();
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        Set<String> unknown = new TreeSet<>();
        NoiseGeneratorSettings settings = registries
                .lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(ResourceKey.create(
                        Registries.NOISE_SETTINGS, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "campaign")))
                .value();
        RuleRegions rules = new RuleRegions(helper, WorldGenerationContext.of(campaign));
        RangeSet<Integer> bare = rules.walk(settings.materialRule().value(), rules.whole());
        rules.place(settings.defaultBlock().getBlock(), bare);
        rules.place(settings.defaultFluid().getBlock(), bare);
        placedBy(placers, "the material rule", rules.placed().keySet());
        rules.placed().forEach((block, ys) -> {
            for (int layer = LayerChain.SURFACE; layer < bands.size(); layer++) {
                CampaignBands.Band band = CampaignBands.ofLayer(layer);
                if (!ys.subRangeSet(Range.closed(band.minY(), band.maxY())).isEmpty()) {
                    bands.get(layer).blocks().add(block);
                }
            }
        });
        Map<Holder<Biome>, Integer> biomeLayers = biomeLayers(campaign);
        List<Holder.Reference<Biome>> ours = registries
                .lookupOrThrow(Registries.BIOME)
                .listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .toList();
        for (Holder.Reference<Biome> biome : ours) {
            Band band = bands.get(biomeLayers.getOrDefault(biome, bands.size() - 1));
            List<JsonElement> encoded = new ArrayList<>();
            for (HolderSet<PlacedFeature> step :
                    biome.value().getGenerationSettings().features()) {
                for (Holder<PlacedFeature> placed : step) {
                    Feature feature = placed.value().feature().value();
                    JsonElement json =
                            Feature.DIRECT_CODEC.encodeStart(ops, feature).getOrThrow();
                    encoded.add(json);
                    String type = json.getAsJsonObject().get("type").getAsString();
                    Set<Block> places = new LinkedHashSet<>(UNNAMED_BLOCKS.getOrDefault(type, List.of()));
                    collectBlocks(json, places);
                    placedBy(
                            placers,
                            Sources.FEATURE
                                    + placed.unwrapKey()
                                            .map(key -> key.identifier().toString())
                                            .orElse(type),
                            places);
                    @Nullable List<Block> unnamed = UNNAMED_BLOCKS.get(type);
                    if (unnamed != null) {
                        band.blocks().addAll(unnamed);
                    } else if (Identifier.parse(type).getNamespace().equals(DeepCharter.MOD_ID)) {
                        Set<Block> named = new LinkedHashSet<>();
                        collectBlocks(json, named);
                        if (named.isEmpty()) {
                            unknown.add(type);
                        }
                    }
                }
            }
            biome.value()
                    .getGenerationSettings()
                    .getCarvers()
                    .forEach(carver -> encoded.add(WorldCarver.DIRECT_CODEC
                            .encodeStart(ops, carver.value())
                            .getOrThrow()));
            encoded.forEach(json -> collectBlocks(json, band.blocks()));
            MobSpawnSettings spawns = Objects.requireNonNullElse(
                    biome.value()
                            .getAttributes()
                            .applyModifier(
                                    EnvironmentAttributes.NATURAL_MOB_SPAWNS,
                                    EnvironmentAttributes.NATURAL_MOB_SPAWNS.defaultValue()),
                    MobSpawnSettings.EMPTY);
            for (MobCategory category : MobCategory.values()) {
                spawns.getMobsToSpawn(category)
                        .unwrap()
                        .forEach(spawn -> band.creatures().add(spawn.value().type()));
            }
        }
        registries.lookupOrThrow(Registries.STRUCTURE).listElements().forEach(structure -> {
            Structure value = structure.value();
            for (Holder.Reference<Biome> biome : ours) {
                expect(
                        helper,
                        !value.biomes().contains(biome),
                        "the structure %s may generate in %s, and this derivation does not walk its pieces",
                        structure.key().identifier(),
                        biome.key().identifier());
            }
        });
        expect(
                helper,
                unknown.isEmpty(),
                "the feature types %s name no block in their config and are not in UNNAMED_BLOCKS, so this derivation "
                        + "cannot see what they place: list the blocks each places",
                unknown);
    }

    /**
     * The band of each biome of the campaign's biome source, read from the source: a layer's zone biomes in that layer,
     * the biome below the layers in none, and the rest, the surface's, in the surface.
     */
    private static Map<Holder<Biome>, Integer> biomeLayers(ServerLevel campaign) {
        BiomeSource source = campaign.getChunkSource().getGenerator().getBiomeSource();
        if (!(source instanceof BandBiomeSource bands)) {
            throw new IllegalStateException(campaign.dimension().identifier() + " has no band biome source");
        }
        Map<Holder<Biome>, Integer> layers = new HashMap<>();
        source.possibleBiomes().forEach(biome -> layers.put(biome, LayerChain.SURFACE));
        for (int index = 0; index < bands.layers().size(); index++) {
            for (Holder<Biome> biome : bands.layers().get(index).biomes()) {
                layers.put(biome, index + 1);
            }
        }
        // The source keeps its biome below the layers to itself; its data names it.
        JsonElement json = BiomeSource.CODEC
                .encodeStart(RegistryOps.create(JsonOps.INSTANCE, campaign.registryAccess()), source)
                .getOrThrow();
        Identifier unbuilt =
                Identifier.parse(json.getAsJsonObject().get("unbuilt").getAsString());
        layers.keySet().removeIf(biome -> biome.is(unbuilt));
        return layers;
    }

    /**
     * Where each block of a material rule may stand, as the Ys its conditions allow: a Y condition and a vertical
     * gradient bound the rows, a {@code not} swaps where its condition may and may not hold, a sequence tries its rules
     * in turn on the rows the ones before may leave bare, and any other condition (noise, stone depth, a Y condition
     * moved by the surface depth) may hold or not on any row. A strata rule may lay any of its rocks over all its
     * rows, and a spans rule walks each span's rule over the span's own rows. A rule of a kind not taught here fails,
     * naming it.
     */
    private static final class RuleRegions {
        private final GameTestHelper helper;
        private final WorldGenerationContext context;
        private final Map<Block, RangeSet<Integer>> placed = new LinkedHashMap<>();

        RuleRegions(GameTestHelper helper, WorldGenerationContext context) {
            this.helper = helper;
            this.context = context;
        }

        RangeSet<Integer> whole() {
            return TreeRangeSet.create(
                    List.of(Range.closedOpen(context.getMinGenY(), context.getMinGenY() + context.getGenDepth())));
        }

        Map<Block, RangeSet<Integer>> placed() {
            return placed;
        }

        void place(Block block, RangeSet<Integer> ys) {
            placed.computeIfAbsent(block, ignored -> TreeRangeSet.create()).addAll(ys);
        }

        /** Walks {@code rule} over the rows {@code ys}, and answers the rows where it may place nothing. */
        RangeSet<Integer> walk(MaterialRule rule, RangeSet<Integer> ys) {
            return switch (rule) {
                case BlockRule block -> {
                    place(block.resultState().getBlock(), ys);
                    yield TreeRangeSet.create();
                }
                case SequenceRule sequence -> {
                    RangeSet<Integer> bare = ys;
                    for (MaterialRule each : sequence.sequence()) {
                        bare = walk(each, bare);
                    }
                    yield bare;
                }
                case ConditionRule condition -> {
                    RangeSet<Integer> bare = walk(condition.thenRun(), within(ys, mayHold(condition.ifTrue())));
                    bare.addAll(within(ys, mayFail(condition.ifTrue())));
                    yield bare;
                }
                case MaterialRule.HolderHolder reference ->
                    walk(reference.holder().value(), ys);
                case StrataRule strata -> {
                    strata.contacts().forEach(contact -> place(contact.upper().getBlock(), ys));
                    place(strata.bottom().getBlock(), ys);
                    yield TreeRangeSet.create();
                }
                case SpansRule spans -> {
                    RangeSet<Integer> left = TreeRangeSet.create(ys);
                    RangeSet<Integer> bare = TreeRangeSet.create();
                    for (SpansRule.Span span : spans.spans()) {
                        RangeSet<Integer> own = within(left, rows(Range.atLeast(span.minY())));
                        left.removeAll(own);
                        bare.addAll(span.thenRun().map(each -> walk(each, own)).orElse(own));
                    }
                    bare.addAll(left);
                    yield bare;
                }
                default -> throw failure(helper, "the material rule %s is not taught to this walk", rule);
            };
        }

        private static RangeSet<Integer> within(RangeSet<Integer> ys, RangeSet<Integer> allowed) {
            RangeSet<Integer> both = TreeRangeSet.create(ys);
            both.removeAll(allowed.complement());
            return both;
        }

        private RangeSet<Integer> mayHold(MaterialCondition condition) {
            return switch (condition) {
                case YCondition y when exact(y) -> rows(Range.atLeast(y.anchor().resolveY(context)));
                case VerticalGradientCondition gradient ->
                    rows(Range.lessThan(gradient.falseAtAndAbove().resolveY(context)));
                case NotCondition not -> mayFail(not.target());
                case MaterialCondition.HolderHolder reference ->
                    mayHold(reference.holder().value());
                default -> rows(Range.all());
            };
        }

        private RangeSet<Integer> mayFail(MaterialCondition condition) {
            return switch (condition) {
                case YCondition y
                when exact(y) -> rows(Range.lessThan(y.anchor().resolveY(context)));
                case VerticalGradientCondition gradient ->
                    rows(Range.greaterThan(gradient.trueAtAndBelow().resolveY(context)));
                case NotCondition not -> mayHold(not.target());
                case MaterialCondition.HolderHolder reference ->
                    mayFail(reference.holder().value());
                default -> rows(Range.all());
            };
        }

        /** A Y condition that the surface and stone depth do not move. */
        private static boolean exact(YCondition y) {
            return y.surfaceDepthMultiplier() == 0 && !y.addStoneDepth();
        }

        private static RangeSet<Integer> rows(Range<Integer> range) {
            return TreeRangeSet.create(List.of(range));
        }
    }

    private static void collectBlocks(JsonElement json, Set<Block> blocks) {
        if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
            Identifier id = Identifier.tryParse(json.getAsString());
            if (id != null) {
                BuiltInRegistries.BLOCK.getOptional(id).ifPresent(blocks::add);
            }
        } else if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(element -> collectBlocks(element, blocks));
        } else if (json.isJsonObject()) {
            json.getAsJsonObject().entrySet().forEach(entry -> collectBlocks(entry.getValue(), blocks));
        }
    }

    /** The palette of every structure file of the colony. */
    private static Set<Block> colonyBlocks(MinecraftServer server) {
        Set<Block> blocks = new LinkedHashSet<>();
        Map<Identifier, Resource> files = new TreeMap<>(server.getResourceManager()
                .listResources("structure/colony", path -> path.getPath().endsWith(".nbt")));
        HolderLookup<Block> lookup = server.registryAccess().lookupOrThrow(Registries.BLOCK);
        files.forEach((path, resource) -> {
            try (InputStream in = resource.open()) {
                CompoundTag structure = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
                structure
                        .getListOrEmpty("palette")
                        .forEach(entry -> blocks.add(NbtUtils.readBlockState(lookup, (CompoundTag) entry)
                                .getBlock()));
            } catch (IOException e) {
                throw new UncheckedIOException("reading " + path, e);
            }
        });
        if (blocks.isEmpty()) {
            throw new IllegalStateException("no colony structure file was read");
        }
        return blocks;
    }

    /**
     * The closure over the ways to get an item from what the world holds; see the class comment. It is walked band by
     * band ({@link #add}, then {@link #close}), so each item is found first in the shallowest band that yields it.
     */
    private static final class Derivation {
        /** Before a block's id, in how an item was got. */
        private static final String BREAKING = "breaking ";

        /** Sets a block with no neighbour update, no {@code onPlace} and no drop from the block it replaces. */
        private static final int QUIET = Block.UPDATE_CLIENTS
                | Block.UPDATE_KNOWN_SHAPE
                | Block.UPDATE_SKIP_ON_PLACE
                | Block.UPDATE_SUPPRESS_DROPS;

        private final GameTestHelper helper;
        private final ServerLevel level;
        private final MinecraftServer server;
        private final ServerPlayer player;
        private final BlockPos at;
        private final ContextMap context;
        /** Each station and the recipes made at it, read once. */
        private final Map<Item, List<Recipe<?>>> madeAt;

        private final Map<Item, Found> found = new LinkedHashMap<>();
        private final Map<Gain.Ware, Map<String, Integer>> sources = new LinkedHashMap<>();
        /** What places each block, by the block's id. */
        private final Map<String, Set<String>> placers;

        private final Set<Block> blocks = new LinkedHashSet<>();
        private final Set<String> rolled = new HashSet<>();
        private final Set<String> transformed = new HashSet<>();
        /** The band being walked: a deep crate of a deeper layer is not broken yet. */
        private int layer = LayerChain.SURFACE;
        /** True once the walk adds the catalyst shop, past every band. */
        private boolean sold;

        Derivation(GameTestHelper helper, Map<String, Set<String>> placers) {
            this.placers = placers;
            this.helper = helper;
            this.level = helper.getLevel();
            this.server = level.getServer();
            this.player = MockPlayers.join(helper, "Deriver").player();
            this.at = helper.absolutePos(new BlockPos(2, 2, 2));
            this.context = SlotDisplayContext.fromLevel(level);
            this.madeAt = stations(server, context);
        }

        /** Adds what band {@code layer} holds: its blocks for the next {@link #close}, and what it yields at once. */
        void add(Band band, int layer) {
            this.layer = layer;
            blocks.addAll(band.blocks());
            band.items().forEach(item -> obtain(new ItemStack(item), "a terminal or a hand-out"));
            band.tables().forEach(this::rollTable);
            band.creatures().forEach(this::killCreature);
        }

        /** Adds what the repair station's catalyst shop sells, after every band. */
        void sell(Set<Item> items) {
            layer++;
            sold = true;
            items.forEach(item -> obtain(new ItemStack(item), "the catalyst shop"));
        }

        /** Walks the ways to get an item until nothing new comes, and answers where each item was found. */
        Map<Item, Found> close() {
            boolean grew = true;
            while (grew) {
                int items = found.size();
                int placed = blocks.size();
                for (Item item : List.copyOf(found.keySet())) {
                    if (item instanceof BlockItem block) {
                        blocks.add(block.getBlock());
                    }
                }
                List<ItemStack> tools = tools();
                for (Block block : List.copyOf(blocks)) {
                    WeatheringCopper.getNext(block).ifPresent(blocks::add);
                    breakBlock(block, tools);
                    bucket(block);
                }
                transforms();
                craft();
                compost();
                fitParts();
                grew = found.size() != items || blocks.size() != placed;
            }
            return found;
        }

        /** A loot table a container holds, or one nothing else names. Only a chest's table is rolled here. */
        private void rollTable(ResourceKey<LootTable> key) {
            LootTable table = server.reloadableRegistries().getLootTable(key);
            expect(
                    helper,
                    table.getParamSet() == LootContextParamSets.CHEST,
                    "the loot table %s is not a chest's, and this derivation rolls only chests",
                    key.identifier());
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(at))
                    .withOptionalParameter(LootContextParams.THIS_ENTITY, player)
                    .create(LootContextParamSets.CHEST);
            for (long seed = 1; seed <= SEEDS; seed++) {
                obtainAll(table.getRandomItems(params, seed), "the loot table " + key.identifier());
            }
        }

        /** What a creature drops when a player kills it: its loot table. One with none (a pod) drops nothing here. */
        private void killCreature(EntityType<?> type) {
            Optional<ResourceKey<LootTable>> key = type.getDefaultLootTable();
            if (key.isEmpty()) {
                return;
            }
            Entity creature = type.create(level, EntitySpawnReason.COMMAND);
            if (creature == null) {
                return;
            }
            creature.setPos(Vec3.atCenterOf(at));
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, creature)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(at))
                    .withParameter(
                            LootContextParams.DAMAGE_SOURCE,
                            level.damageSources().playerAttack(player))
                    .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, player)
                    .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player)
                    .withOptionalParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                    .create(LootContextParamSets.ENTITY);
            LootTable table = server.reloadableRegistries().getLootTable(key.get());
            for (long seed = 1; seed <= SEEDS; seed++) {
                obtainAll(table.getRandomItems(params, seed), "killing " + EntityType.getKey(type));
            }
            creature.discard();
        }

        /** What one roll of a loot table gives: of what sells, all of a kind counts as one stack. */
        private void obtainAll(List<ItemStack> roll, String how) {
            Map<Item, ItemStack> joined = new LinkedHashMap<>();
            for (ItemStack stack : roll) {
                obtain(stack, how);
                ItemStack all = joined.get(stack.getItem());
                if (all == null) {
                    joined.put(stack.getItem(), stack.copy());
                } else {
                    all.grow(stack.getCount());
                }
            }
            joined.values().forEach(all -> obtain(all, how));
        }

        private void obtain(ItemStack stack, String how) {
            if (stack.isEmpty()) {
                return;
            }
            found.putIfAbsent(stack.getItem(), new Found(layer, sold, how));
            Optional<Gain.Ware> sells = OreRegistry.typeOf(stack)
                    .map(OreType::sale)
                    .or(() -> FindRegistry.findOf(stack).map(find -> find.kind().sale()));
            if (sells.isPresent()) {
                Set<String> from = how.startsWith(BREAKING)
                        ? placers.getOrDefault(how.substring(BREAKING.length()), Set.of(how))
                        : Set.of(how);
                Map<String, Integer> most = sources.computeIfAbsent(sells.get(), ignored -> new TreeMap<>());
                from.forEach(source -> most.merge(source, stack.getCount(), Math::max));
            }
        }

        /**
         * Every way found so far to get each thing that sells, and the most of it that came at once. For a block in the
         * world the way is what places it.
         */
        Map<Gain.Ware, Map<String, Integer>> sources() {
            return sources;
        }

        /** Whether {@code state} stands in the band walked so far: a deep crate rolls its own layer's table. */
        private boolean reached(BlockState state) {
            return !state.hasProperty(CaveCrateBlock.LAYER) || state.getValue(CaveCrateBlock.LAYER) <= layer;
        }

        /**
         * The states a block can be in here: never waterlogged, since water comes only from a fluid the world holds.
         */
        private static List<BlockState> statesOf(Block block) {
            List<BlockState> states = block.getStateDefinition().getPossibleStates().stream()
                    .filter(state -> !state.hasProperty(BlockStateProperties.WATERLOGGED)
                            || !state.getValue(BlockStateProperties.WATERLOGGED))
                    .toList();
            return states.size() <= ALL_STATES_UP_TO ? states : List.of(block.defaultBlockState());
        }

        /** Tools that harvest a block: the bare hand and every obtainable item that is a tool. */
        private List<ItemStack> tools() {
            List<ItemStack> tools = new ArrayList<>();
            tools.add(ItemStack.EMPTY);
            for (Item item : found.keySet()) {
                ItemStack stack = new ItemStack(item);
                if (stack.has(DataComponents.TOOL)) {
                    tools.add(stack);
                }
            }
            return tools;
        }

        /**
         * Breaking each state of the block with each tool that may harvest it, which survival allows (a hardness of -1
         * does not).
         */
        private void breakBlock(Block block, List<ItemStack> tools) {
            Optional<ResourceKey<LootTable>> key = block.getLootTable();
            if (key.isEmpty()) {
                return;
            }
            LootTable table = server.reloadableRegistries().getLootTable(key.get());
            for (BlockState state : statesOf(block)) {
                if (state.isAir() || state.getDestroySpeed(level, at) < 0 || !reached(state)) {
                    continue;
                }
                boolean first = true;
                for (ItemStack tool : tools) {
                    if (state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) {
                        continue;
                    }
                    int seeds = first ? SEEDS : OTHER_TOOL_SEEDS;
                    first = false;
                    if (!rolled.add(state + "|" + id(tool.getItem()))) {
                        continue;
                    }
                    LootParams params = new LootParams.Builder(level)
                            .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(at))
                            .withParameter(LootContextParams.BLOCK_STATE, state)
                            .withParameter(LootContextParams.TOOL, tool)
                            .withOptionalParameter(LootContextParams.THIS_ENTITY, player)
                            .create(LootContextParamSets.BLOCK);
                    for (long seed = 1; seed <= seeds; seed++) {
                        obtainAll(table.getRandomItems(params, seed), BREAKING + BuiltInRegistries.BLOCK.getKey(block));
                    }
                }
            }
        }

        /** A bucket fills from a fluid source the world holds. */
        private void bucket(Block block) {
            if (!found.containsKey(Items.BUCKET)) {
                return;
            }
            for (BlockState state : statesOf(block)) {
                if (state.getFluidState().isSource()) {
                    obtain(
                            new ItemStack(state.getFluidState().getType().getBucket()),
                            "filling a bucket from " + BuiltInRegistries.BLOCK.getKey(block));
                }
            }
        }

        /**
         * A tool that transforms blocks (an axe strips a log), used on the top of every state of every block: the block
         * it leaves is then broken like any other, and what the transform drops is picked up. One tool of each
         * transform is enough.
         */
        private void transforms() {
            Map<Holder<BlockTransformer>, ItemStack> byTransform = new LinkedHashMap<>();
            for (Item item : found.keySet()) {
                ItemStack stack = new ItemStack(item);
                Holder<BlockTransformer> transform = stack.get(DataComponents.BLOCK_TRANSFORMER);
                if (transform != null) {
                    byTransform.putIfAbsent(transform, stack);
                }
            }
            AABB around = new AABB(at).inflate(2);
            for (ItemStack tool : byTransform.values()) {
                for (Block block : List.copyOf(blocks)) {
                    for (BlockState state : statesOf(block)) {
                        if (state.isAir()
                                || !state.getFluidState().isEmpty()
                                || !reached(state)
                                || !transformed.add(state + "|" + id(tool.getItem()))) {
                            continue;
                        }
                        level.setBlock(at, state, QUIET);
                        player.setItemInHand(InteractionHand.MAIN_HAND, tool.copy());
                        tool.copy()
                                .useOn(new UseOnContext(
                                        player,
                                        InteractionHand.MAIN_HAND,
                                        new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)));
                        blocks.add(level.getBlockState(at).getBlock());
                        for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, around)) {
                            obtain(
                                    drop.getItem(),
                                    "using " + id(tool.getItem()) + " on " + BuiltInRegistries.BLOCK.getKey(block));
                            drop.discard();
                        }
                    }
                }
            }
            level.setBlock(at, Blocks.AIR.defaultBlockState(), QUIET);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        /**
         * Every recipe, the ones this build leaves out included: one whose every ingredient has an obtainable item,
         * made at an obtainable station (a crafting recipe that fits the inventory's 2 x 2 grid needs none), makes its
         * results obtainable. A special recipe (map cloning, dyeing) has no ingredient list to read and is skipped.
         */
        private void craft() {
            server.reloadableRegistries()
                    .lookup()
                    .lookupOrThrow(Registries.RECIPE)
                    .listElements()
                    .forEach(holder -> {
                        Recipe<?> recipe = holder.value();
                        if (!readable(recipe) || !fed(recipe)) {
                            return;
                        }
                        for (RecipeDisplay display : recipe.display()) {
                            if (stationObtainable(display)) {
                                display.result().resolveForStacks(context).stream()
                                        .filter(stack -> !idle(stack.getItem()))
                                        .forEach(stack -> obtain(
                                                stack,
                                                "the recipe " + holder.key().identifier()));
                            }
                        }
                    });
        }

        /** A special recipe (map cloning, dyeing) has no ingredient list to read. */
        private static boolean readable(Recipe<?> recipe) {
            return !recipe.isSpecial() && !recipe.placementInfo().isImpossibleToPlace();
        }

        /** Whether every ingredient of {@code recipe} takes an item found so far. */
        private boolean fed(Recipe<?> recipe) {
            for (Ingredient ingredient : recipe.placementInfo().ingredients()) {
                if (ingredient.display().resolveForStacks(context).stream()
                        .noneMatch(stack -> found.containsKey(stack.getItem()))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Whether {@code item} is a station no recipe made at it can be fed yet (#2133): crafting one would give a
         * player a screen that refuses everything, and the recipe filter drops the recipe of an unlisted item, so a
         * station whose every recipe is left out is left out itself. A station is an item some recipe names as where
         * it is made; it counts once one of those has its ingredients, since its results then count too.
         */
        private boolean idle(Item item) {
            List<Recipe<?>> work = madeAt.get(item);
            return work != null && work.stream().noneMatch(this::fed);
        }

        /** The stations found, from any source, that no recipe made at them can be fed. */
        Set<String> idleStations() {
            return found.keySet().stream()
                    .filter(this::idle)
                    .map(ObtainableItemsTest::id)
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        /** Each item some readable recipe names as its station, with those recipes. */
        private static Map<Item, List<Recipe<?>>> stations(MinecraftServer server, ContextMap context) {
            Map<Item, List<Recipe<?>>> stations = new HashMap<>();
            server.reloadableRegistries()
                    .lookup()
                    .lookupOrThrow(Registries.RECIPE)
                    .listElements()
                    .map(Holder.Reference::value)
                    .filter(Derivation::readable)
                    .forEach(recipe -> recipe.display().stream()
                            .flatMap(display -> display.craftingStation().resolveForStacks(context).stream())
                            .map(ItemStack::getItem)
                            .distinct()
                            .forEach(station -> stations.computeIfAbsent(station, ignored -> new ArrayList<>())
                                    .add(recipe)));
            return stations;
        }

        private boolean stationObtainable(RecipeDisplay display) {
            List<ItemStack> stations = display.craftingStation().resolveForStacks(context);
            if (stations.isEmpty() || fitsTheInventoryGrid(display)) {
                return true;
            }
            return stations.stream().anyMatch(station -> found.containsKey(station.getItem()));
        }

        private static boolean fitsTheInventoryGrid(RecipeDisplay display) {
            return switch (display) {
                case ShapedCraftingRecipeDisplay shaped -> shaped.width() <= 2 && shaped.height() <= 2;
                case ShapelessCraftingRecipeDisplay shapeless ->
                    shapeless.ingredients().size() <= 4;
                default -> false;
            };
        }

        /** A crafted unit fitted to a pod becomes a tier 1 part, which the pod's screen gives up as an item. */
        private void fitParts() {
            for (ComponentTrack track : ComponentTrack.values()) {
                if (track.hasUnit() && found.containsKey(PartUnits.unit(track))) {
                    obtain(new ItemStack(ComponentItems.item(track)), "fitting " + id(PartUnits.unit(track)));
                }
            }
        }

        /** A composter turns any compostable item into bone meal. */
        private void compost() {
            if (found.containsKey(Items.COMPOSTER)
                    && found.keySet().stream().anyMatch(item -> new ItemStack(item).has(DataComponents.COMPOSTABLE))) {
                obtain(new ItemStack(Items.BONE_MEAL), "a composter");
            }
        }
    }
}
