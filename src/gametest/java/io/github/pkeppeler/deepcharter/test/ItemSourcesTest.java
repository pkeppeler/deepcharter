package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ItemSources;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * #1984: the parts catalogue's line under NOT CRAFTED names where an item is found, read from the loot tables. Every
 * place named yields the item when its table is rolled, so a loot table change that drops an item fails here until the
 * line follows; salvage cloth is found in salvage crates; every table of ours is read; a table nothing names has a line
 * for its name and a fallback.
 */
public class ItemSourcesTest {
    /** The most seeds rolled for one state of one place before an item it is named for counts as missing. */
    private static final int MAX_SEEDS = 20_000;

    /** Looked up when a test runs: the class can load before the mod registers its items. */
    private static final Identifier SALVAGE_CLOTH = Identifier.fromNamespaceAndPath("deepcharter", "salvage_cloth");

    /** Rolls every place's table and fails on an item it is named for that it never yields. */
    @GameTest(maxTicks = 400)
    public void everyPlaceYieldsTheItemsItIsNamedFor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Map<ResourceKey<LootTable>, Set<Item>> claimed = new HashMap<>();
        ItemSources.of(level.getServer())
                .forEach((item, places) ->
                        places.forEach(place -> claimed.computeIfAbsent(place.table(), ignored -> new HashSet<>())
                                .add(item)));
        if (claimed.isEmpty()) {
            throw helper.assertionException("the loot tables name no place for any item");
        }
        List<String> missing = new ArrayList<>();
        claimed.forEach((table, items) -> {
            Set<Item> unseen = new HashSet<>(items);
            for (LootParams params : params(level, table)) {
                LootTable loot = level.getServer().reloadableRegistries().getLootTable(table);
                for (long seed = 1; seed <= MAX_SEEDS && !unseen.isEmpty(); seed++) {
                    loot.getRandomItems(params, HashCommon.mix(seed)).stream()
                            .map(ItemStack::getItem)
                            .forEach(unseen::remove);
                }
            }
            unseen.forEach(item -> missing.add(BuiltInRegistries.ITEM.getKey(item) + " from " + table.identifier()));
        });
        if (!missing.isEmpty()) {
            throw helper.assertionException("places named that never yielded the item: %s", missing);
        }
        helper.succeed();
    }

    /**
     * Salvage cloth, which no recipe makes, is found in salvage crates, among all its places (the payload sends only
     * the first few), and is sent with places.
     */
    @GameTest
    public void salvageClothIsFoundInSalvageCrates(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Item cloth = item(helper, SALVAGE_CLOTH);
        List<ItemSources.Place> places = ItemSources.of(server).getOrDefault(cloth, List.of());
        ResourceKey<LootTable> crate =
                SurfaceBlocks.SALVAGE_CRATE.getLootTable().orElseThrow();
        if (places.stream().noneMatch(place -> place.table().equals(crate))) {
            throw helper.assertionException(
                    "salvage cloth's places hold the salvage crate's table, found %s",
                    places.stream().map(place -> place.table().identifier()).toList());
        }
        if (RecipeUnlocksPayload.of(server)
                .sources()
                .getOrDefault(cloth, List.of())
                .isEmpty()) {
            throw helper.assertionException("salvage cloth is sent with no places");
        }
        helper.succeed();
    }

    /** Every loot table of ours the server loaded was read: none is dropped from the sources unseen. */
    @GameTest
    public void everyLoadedTableOfOursIsRead(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Set<Identifier> loaded = server.reloadableRegistries()
                .lookup()
                .lookupOrThrow(Registries.LOOT_TABLE)
                .listElementIds()
                .map(ResourceKey::identifier)
                .filter(id -> id.getNamespace().equals(DeepCharter.MOD_ID))
                .collect(Collectors.toSet());
        Set<Identifier> unread = new HashSet<>(loaded);
        unread.removeAll(ItemSources.tablesRead(server));
        if (loaded.isEmpty() || !unread.isEmpty()) {
            throw helper.assertionException(
                    "of %s loot tables of ours, these were not read: %s", loaded.size(), unread);
        }
        helper.succeed();
    }

    /**
     * An item is sent with places when no recipe makes it, or when it has a place and nothing its recipes take has
     * one, or a recipe, of its own: gaining a recipe costs an item no source a new crew can reach (#2443). Never more
     * places than the payload holds, and a block is never named as the source of itself.
     */
    @GameTest
    public void anItemFoundBeforeItIsMadeIsSentWithPlaces(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RecipeUnlocksPayload payload = RecipeUnlocksPayload.of(server);
        Map<Item, List<ItemSources.Place>> all = ItemSources.of(server);
        List<String> wrong = new ArrayList<>();
        all.keySet().forEach(item -> {
            // The unlockers sent leave out the item itself and what the world does not yield.
            List<Item> takes = payload.unlockers().get(item);
            boolean way = takes != null
                    && takes.stream()
                            .anyMatch(each ->
                                    all.containsKey(each) || payload.unlockers().containsKey(each));
            if (way == payload.sources().containsKey(item)) {
                wrong.add(BuiltInRegistries.ITEM.getKey(item)
                        + (way ? " can be made from what is named, yet has places" : " lost its places"));
            }
        });
        payload.sources().forEach((item, places) -> {
            if (places.isEmpty() || places.size() > RecipeUnlocksPayload.MAX_PLACES) {
                wrong.add(BuiltInRegistries.ITEM.getKey(item) + " is sent with " + places.size() + " places");
            }
        });
        Item timber = SurfaceBlocks.SALVAGE_TIMBER.asItem();
        Component crate = SurfaceBlocks.SALVAGE_CRATE.getName();
        if (!payload.unlockers().containsKey(timber)
                || !payload.sources().getOrDefault(timber, List.of()).contains(crate)) {
            wrong.add("salvage timber, cut from a beam, is not sent with the salvage crate, but "
                    + payload.sources().get(timber));
        }
        if (!wrong.isEmpty()) {
            throw helper.assertionException("sources sent wrongly: %s", wrong);
        }
        ItemSources.of(server)
                .forEach((item, places) -> places.forEach(place -> {
                    Block block = blockOf(place.table());
                    if (block != null && block.asItem() == item) {
                        throw helper.assertionException("%s is named as a source of itself", block);
                    }
                }));
        helper.succeed();
    }

    /**
     * A table nothing else names, not a block's or a creature's, has a line for its name, and its id in words for a
     * client with no line, as a datapack's table has none.
     */
    @GameTest
    public void everyNamedTableHasALine(GameTestHelper helper) {
        List<String> unnamed = new ArrayList<>();
        ItemSources.of(helper.getLevel().getServer()).values().stream()
                .flatMap(List::stream)
                .distinct()
                .forEach(place -> {
                    if (place.name().getContents() instanceof TranslatableContents contents
                            && contents.getKey()
                                    .equals(ItemSources.nameKey(place.table().identifier()))
                            && (!Language.getInstance().has(contents.getKey())
                                    || contents.getFallback() == null
                                    || contents.getFallback().isBlank())) {
                        unnamed.add(contents.getKey() + " (fallback " + contents.getFallback() + ")");
                    }
                });
        if (!unnamed.isEmpty()) {
            throw helper.assertionException("places with no line for their name: %s", unnamed);
        }
        helper.succeed();
    }

    /** The parameters to roll {@code table} with: each state of its block, or as a chest. */
    private static List<LootParams> params(ServerLevel level, ResourceKey<LootTable> table) {
        Block block = blockOf(table);
        if (block == null) {
            return List.of(new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .create(LootContextParamSets.CHEST));
        }
        List<LootParams> params = new ArrayList<>();
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            params.add(new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .withParameter(LootContextParams.BLOCK_STATE, state)
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                    .create(LootContextParamSets.BLOCK));
        }
        return params;
    }

    private static Item item(GameTestHelper helper, Identifier id) {
        return BuiltInRegistries.ITEM
                .getOptional(id)
                .orElseThrow(() -> helper.assertionException("%s is not registered", id));
    }

    private static @Nullable Block blockOf(ResourceKey<LootTable> table) {
        for (Block block : BuiltInRegistries.BLOCK) {
            Optional<ResourceKey<LootTable>> key = block.getLootTable();
            if (key.isPresent() && key.get().equals(table)) {
                return block;
            }
        }
        return null;
    }
}
