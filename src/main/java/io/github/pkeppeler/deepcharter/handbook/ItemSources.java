package io.github.pkeppeler.deepcharter.handbook;

import com.google.common.base.Splitter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jspecify.annotations.Nullable;

/**
 * Where each item of the campaign is found, read from the loot tables the server loaded (#1984, ADR 0175), so the parts
 * catalogue can say where to fetch an item no recipe makes. There is no hand-kept list: a change to a loot table moves
 * the line with it, and {@code ItemSourcesTest} rolls every table named and fails on a place that does not yield the
 * item.
 *
 * <p>An item's places are in the order a player reaches them, as far as that is known: the surface's salvage crate,
 * which needs no pod, first, then the rest by table id (#2261).
 *
 * <p>A <em>place</em> is a loot table of ours that the player meets: a block of ours that breaks into it (the block's
 * name), a creature of ours that drops it (the creature's name), or a table of ours that nothing else names, such as
 * the wreck's locker, named by its line {@code deepcharter.catalogue.place.<path>}, or by its id in words when a
 * datapack's table has none. A table another table names (a deep crate's contents) is no place of its own: what it
 * yields is found at the place that names it. A block that drops itself is no source of its own item. Terminals and
 * hand-outs are code, not loot, and are not read here.
 */
public final class ItemSources {
    private static final String LOOT_TABLE = "loot_table";
    private static final String JSON = ".json";
    private static final String ITEM_ENTRY = "minecraft:item";
    private static final String TAG_ENTRY = "minecraft:tag";
    private static final String TABLE_ENTRY = "minecraft:loot_table";

    /** A loot table of ours the player meets, by its name. */
    public record Place(ResourceKey<LootTable> table, Component name) {}

    private ItemSources() {}

    /**
     * Every obtainable item each place yields, each with its places, the salvage crate first and then in table order.
     * Call on the server thread: it reads the server's resources, the block and creature registries' loot tables and
     * the item tags {@link ObtainableItems} checks, which {@code /reload} rebinds there.
     */
    public static Map<Item, List<Place>> of(MinecraftServer server) {
        return of(read(server.getResourceManager()));
    }

    /** The loot tables of ours that were read, by id: every one the server loaded, unless a file could not be read. */
    // test-seam: the test checks no shipped table was dropped
    public static Set<Identifier> tablesRead(MinecraftServer server) {
        return read(server.getResourceManager()).keySet();
    }

    private static Map<Item, List<Place>> of(Map<Identifier, Contents> tables) {
        Set<Identifier> named = new HashSet<>();
        tables.values().forEach(contents -> named.addAll(contents.tables()));
        Map<Item, List<Place>> sources = new HashMap<>();
        Optional<Identifier> crate = SurfaceBlocks.SALVAGE_CRATE.getLootTable().map(ResourceKey::identifier);
        List<Root> nearestFirst = roots(tables, named).stream()
                .sorted(Comparator.comparing(
                        (Root root) -> !Optional.of(root.table()).equals(crate)))
                .toList();
        for (Root root : nearestFirst) {
            for (Item item : yieldOf(root.table(), tables)) {
                if (item != root.self() && ObtainableItems.isObtainable(new ItemStack(item))) {
                    sources.computeIfAbsent(item, ignored -> new ArrayList<>()).add(root.place());
                }
            }
        }
        return sources;
    }

    /** What a table names: items, item tags and other tables. */
    private record Contents(Set<Item> items, Set<TagKey<Item>> tags, Set<Identifier> tables) {}

    /** A place, and the item that is the block itself when it is a block's table. */
    private record Root(
            Identifier table, Place place, @Nullable Item self) {}

    /** Every loot table of ours the resources hold, by id. */
    private static Map<Identifier, Contents> read(ResourceManager resources) {
        Map<Identifier, Contents> tables = new HashMap<>();
        Map<Identifier, Resource> files = resources.listResources(
                LOOT_TABLE,
                file -> file.getNamespace().equals(DeepCharter.MOD_ID)
                        && file.getPath().endsWith(JSON));
        files.forEach((file, resource) -> {
            String path = file.getPath();
            Identifier id = Identifier.fromNamespaceAndPath(
                    file.getNamespace(), path.substring(LOOT_TABLE.length() + 1, path.length() - JSON.length()));
            try (Reader reader = resource.openAsReader()) {
                Contents contents = new Contents(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
                walk(JsonParser.parseReader(reader), contents);
                tables.put(id, contents);
            } catch (IOException | JsonParseException e) {
                // A file that cannot be opened or is not JSON: the loot loader parses the same file and refuses it too,
                // so the table is not in the game either. Any other exception is a bug here and is not caught.
                DeepCharter.LOGGER.warn("Could not read loot table {} for the item sources", id, e);
            }
        });
        return tables;
    }

    /**
     * Collects every item entry, tag entry and table reference in {@code json}, at any depth. A name that is not an id
     * is skipped: the loot loader refuses a table that holds one.
     */
    private static void walk(JsonElement json, Contents contents) {
        if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(each -> walk(each, contents));
            return;
        }
        if (!json.isJsonObject()) {
            return;
        }
        JsonObject object = json.getAsJsonObject();
        String type = string(object, "type");
        if (ITEM_ENTRY.equals(type)) {
            // registry-lookup: a loot table names the item
            id(object, "name").flatMap(BuiltInRegistries.ITEM::getOptional).ifPresent(contents.items()::add);
        } else if (TAG_ENTRY.equals(type)) {
            id(object, "name").ifPresent(id -> contents.tags().add(TagKey.create(Registries.ITEM, id)));
        } else if (TABLE_ENTRY.equals(type)) {
            id(object, "value").ifPresent(contents.tables()::add);
        }
        object.entrySet().forEach(entry -> walk(entry.getValue(), contents));
    }

    private static Optional<Identifier> id(JsonObject object, String key) {
        return Optional.ofNullable(string(object, key)).map(Identifier::tryParse);
    }

    private static @Nullable String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
    }

    /**
     * The places among {@code tables}, by table id. When blocks or creatures share a table, the first in registry order
     * names the place.
     */
    private static List<Root> roots(Map<Identifier, Contents> tables, Set<Identifier> named) {
        Map<Identifier, Root> roots = new HashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            block.getLootTable()
                    .map(ResourceKey::identifier)
                    .filter(tables::containsKey)
                    .ifPresent(id -> roots.putIfAbsent(id, new Root(id, place(id, block.getName()), block.asItem())));
        }
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            type.getDefaultLootTable()
                    .map(ResourceKey::identifier)
                    .filter(tables::containsKey)
                    .ifPresent(id -> roots.putIfAbsent(id, new Root(id, place(id, type.getDescription()), null)));
        }
        for (Identifier id : tables.keySet()) {
            if (!named.contains(id) && !roots.containsKey(id)) {
                roots.put(
                        id,
                        new Root(id, place(id, Component.translatableWithFallback(nameKey(id), fallback(id))), null));
            }
        }
        return roots.values().stream()
                .sorted(Comparator.comparing(root -> root.table().toString()))
                .toList();
    }

    /** The line that names a table nothing else names, which is not a block's or a creature's. */
    public static String nameKey(Identifier table) {
        return "deepcharter.catalogue.place." + table.getPath().replace('/', '.');
    }

    /**
     * The name a client shows for a table with no {@link #nameKey} line, such as one a datapack adds: its last path
     * part in words, {@code chests/wreck_locker} as "Wreck Locker".
     */
    static String fallback(Identifier table) {
        String last = table.getPath().substring(table.getPath().lastIndexOf('/') + 1);
        StringBuilder name = new StringBuilder();
        for (String word : Splitter.on('_').omitEmptyStrings().split(last)) {
            if (!name.isEmpty()) {
                name.append(' ');
            }
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return name.toString();
    }

    private static Place place(Identifier table, Component name) {
        return new Place(ResourceKey.create(Registries.LOOT_TABLE, table), name);
    }

    /** Every item {@code table} can yield, through the tables it names. */
    private static Set<Item> yieldOf(Identifier table, Map<Identifier, Contents> tables) {
        Set<Item> items = new LinkedHashSet<>();
        Set<Identifier> seen = new HashSet<>();
        Deque<Identifier> next = new ArrayDeque<>(List.of(table));
        while (!next.isEmpty()) {
            Identifier id = next.pop();
            Contents contents = tables.get(id);
            if (!seen.add(id) || contents == null) {
                continue;
            }
            items.addAll(contents.items());
            for (TagKey<Item> tag : contents.tags()) {
                BuiltInRegistries.ITEM.getTagOrEmpty(tag).forEach(holder -> items.add(holder.value()));
            }
            next.addAll(contents.tables());
        }
        return items;
    }
}
