package io.github.pkeppeler.deepcharter.test;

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
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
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
 * line follows; salvage cloth is found in salvage crates; a table nothing names has a line for its name.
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

    /** Salvage cloth, which no recipe makes, is sent with the salvage crate among its places. */
    @GameTest
    public void salvageClothIsFoundInSalvageCrates(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<Component> places =
                RecipeUnlocksPayload.of(server).sources().getOrDefault(item(helper, SALVAGE_CLOTH), List.of());
        String crate = SurfaceBlocks.SALVAGE_CRATE.getName().getString();
        if (places.stream().noneMatch(place -> place.getString().equals(crate))) {
            throw helper.assertionException(
                    "salvage cloth's places name the %s, sent %s",
                    crate, places.stream().map(Component::getString).toList());
        }
        helper.succeed();
    }

    /**
     * Only an item no recipe makes is sent with places, never more than the payload holds, and a block is never named
     * as the source of itself.
     */
    @GameTest
    public void onlyItemsNoRecipeMakesAreSentWithPlaces(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RecipeUnlocksPayload payload = RecipeUnlocksPayload.of(server);
        payload.sources().forEach((item, places) -> {
            if (payload.unlockers().containsKey(item)) {
                throw helper.assertionException(
                        "%s is made by a recipe, yet is sent with places", BuiltInRegistries.ITEM.getKey(item));
            }
            if (places.isEmpty() || places.size() > RecipeUnlocksPayload.MAX_PLACES) {
                throw helper.assertionException(
                        "%s is sent with %s places", BuiltInRegistries.ITEM.getKey(item), places.size());
            }
        });
        ItemSources.of(server)
                .forEach((item, places) -> places.forEach(place -> {
                    Block block = blockOf(place.table());
                    if (block != null && block.asItem() == item) {
                        throw helper.assertionException("%s is named as a source of itself", block);
                    }
                }));
        helper.succeed();
    }

    /** A table nothing else names, not a block's or a creature's, has a line for its name. */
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
                            && !Language.getInstance().has(contents.getKey())) {
                        unnamed.add(contents.getKey());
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
