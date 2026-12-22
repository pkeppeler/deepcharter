package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The salvage crates the bootstrap's recipes take, for {@link SalvageLotsTest}. What a recipe asks comes from the
 * shipped recipe file, and what a crate holds from the real loot table with fixed seeds (as {@link SalvageRenewalTest}
 * does). No world is built.
 */
final class BootstrapCost {
    /** How many different runs of crates the measurement starts at: crate n of a run is seed n, so each start is another player's luck. */
    static final int STARTS = 1500;
    /** The longest run of crates one start may need before the measurement gives up. */
    static final int MOST_CRATES = 200;

    private BootstrapCost() {}

    /** What a recipe asks, by ingredient. */
    record Needs(int iron, int copper, int redstone) {
        static final Needs NONE = new Needs(0, 0, 0);

        Needs plus(Needs other) {
            return new Needs(iron + other.iron, copper + other.copper, redstone + other.redstone);
        }
    }

    /** The shipped shaped recipe of {@code item}, as the JSON in the mod's data. */
    static JsonObject recipe(String path) {
        try (InputStream stream =
                BootstrapCost.class.getResourceAsStream("/data/deepcharter/recipe/" + path + ".json")) {
            if (stream == null) {
                throw new IllegalStateException("no recipe " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(path, e);
        }
    }

    /** The ingredient ids of each cell of a shaped recipe, row by row; an empty cell is "". */
    static List<String> cells(JsonObject recipe) {
        JsonObject key = recipe.getAsJsonObject("key");
        List<String> cells = new ArrayList<>();
        for (var row : recipe.getAsJsonArray("pattern")) {
            for (char cell : row.getAsString().toCharArray()) {
                cells.add(cell == ' ' ? "" : key.get(String.valueOf(cell)).getAsString());
            }
        }
        return cells;
    }

    /**
     * The iron, copper and redstone the shipped shaped recipe of {@code item} asks for; anything else fails the test.
     */
    static Needs needs(String item) {
        int iron = 0;
        int copper = 0;
        int redstone = 0;
        for (String cell : cells(recipe(item))) {
            switch (cell) {
                case "" -> {}
                case "minecraft:iron_ingot" -> iron++;
                case "minecraft:copper_ingot" -> copper++;
                case "minecraft:redstone" -> redstone++;
                default ->
                    throw new IllegalStateException(item + " asks for " + cell + ", not iron, copper or redstone");
            }
        }
        return new Needs(iron, copper, redstone);
    }

    static String path(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getPath();
    }

    /** Scrap iron, scrap copper and redstone of crates 1 to {@code count}, each from the real loot table with its own seed. */
    static int[][] crateDrops(ServerLevel level, int count) {
        int[][] drops = new int[count + 1][3];
        for (int crate = 1; crate <= count; crate++) {
            for (ItemStack drop : SalvageBootstrapTest.drops(level, SurfaceBlocks.SALVAGE_CRATE, crate)) {
                String path = BuiltInRegistries.ITEM.getKey(drop.getItem()).toString();
                if (path.equals(DeepCharter.MOD_ID + ":scrap_iron")) {
                    drops[crate][0] += drop.getCount();
                } else if (path.equals(DeepCharter.MOD_ID + ":scrap_copper")) {
                    drops[crate][1] += drop.getCount();
                } else if (path.equals("minecraft:redstone")) {
                    drops[crate][2] += drop.getCount();
                }
            }
        }
        return drops;
    }

    /** The crates a player breaks, starting after crate {@code start}, until the bag holds {@code needs}. */
    static int cratesFor(int[][] drops, int start, Needs needs) {
        int iron = 0;
        int copper = 0;
        int redstone = 0;
        for (int crate = 1; crate <= MOST_CRATES; crate++) {
            int[] drop = drops[start + crate];
            iron += drop[0];
            copper += drop[1];
            redstone += drop[2];
            if (iron >= needs.iron() && copper >= needs.copper() && redstone >= needs.redstone()) {
                return crate;
            }
        }
        throw new IllegalStateException(MOST_CRATES + " crates did not hold " + needs);
    }

    record Spread(double mean, int median, int ninetieth) {
        static Spread of(int[] crates) {
            int[] sorted = crates.clone();
            Arrays.sort(sorted);
            return new Spread(
                    Arrays.stream(sorted).average().orElse(0),
                    sorted[sorted.length / 2],
                    sorted[sorted.length * 9 / 10]);
        }

        @Override
        public String toString() {
            return String.format("mean %.1f, median %d, 90th %d", mean, median, ninetieth);
        }
    }

    static Spread crates(ServerLevel level, Needs needs) {
        int[][] drops = crateDrops(level, STARTS + MOST_CRATES);
        int[] crates = new int[STARTS];
        for (int start = 0; start < STARTS; start++) {
            crates[start] = cratesFor(drops, start, needs);
        }
        return Spread.of(crates);
    }
}
