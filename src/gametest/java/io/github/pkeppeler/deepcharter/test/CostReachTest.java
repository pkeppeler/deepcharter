package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.google.common.base.Splitter;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.test.support.BandCost.Window;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.material.Fluid;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The cost pair measures only the bands a change can reach (#2451, ADR 0124), which {@code tools/cost_reach.py} works
 * out from the data files. Here the running game says what each window's world generates from, and every file of it
 * must be in the tool's answer for that band ({@value #TABLE}, which {@code test_cost_reach.py} holds equal to the
 * tool): a reach that is too narrow fails.
 *
 * <p>The game's side shares nothing with the tool. The biomes are those the generator's own resolver gives in the
 * window's rows. From them, the noise settings and the structure sets, {@link Collector} walks the objects
 * themselves, field by field, and takes down every registry entry and tag it meets, whatever kind of field holds it.
 * What Java looks up by name while it generates is in no object, and is {@code test_cost_reach.py}'s to hold.
 */
public class CostReachTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(CostReachTest.class);
    static final String TABLE = "/cost-reach.tsv";
    private static final String EVERY = "every";
    /** Columns sampled to each side of the origin, and the blocks between two, so that every surface biome is met. */
    private static final int SAMPLES = 24;

    private static final int SAMPLE_STEP = 96;
    /** What the collector must have met somewhere, or it has gone blind and its silence proves nothing. */
    private static final Set<String> KINDS = Set.of(
            "worldgen/biome",
            "worldgen/placed_feature",
            "worldgen/feature",
            "worldgen/noise_settings",
            "worldgen/material_rule",
            "worldgen/density_function",
            "worldgen/noise",
            "worldgen/structure_set",
            "dimension_type",
            "tags/block");

    @GameTest
    public void everyFileAWindowGeneratesFromIsInTheToolsReach(GameTestHelper helper) throws IOException {
        Map<String, String> table = table();
        Set<String> kinds = new TreeSet<>();
        Set<Holder<Biome>> met = new LinkedHashSet<>();
        List<String> missing = new ArrayList<>();
        for (Window window : CampaignCostTest.WINDOWS) {
            String band = window.world().substring("campaign_".length());
            Set<String> files = new TreeSet<>();
            for (String world : List.of(window.world(), window.floor())) {
                ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), world);
                Set<Holder<Biome>> biomes = biomesIn(level);
                met.addAll(biomes);
                files.addAll(filesOf(level, biomes, kinds));
            }
            LOGGER.info("[cost-reach] {} generates from {} files of ours: {}", window.world(), files.size(), files);
            for (String file : files) {
                String bands = table.get("src/main/resources/data/" + file);
                if (bands == null) {
                    bands = table.get("src/gametest/resources/data/" + file);
                }
                if (bands == null || !reaches(bands, band)) {
                    missing.add(file + " for " + band + " (the tool says " + bands + ")");
                }
            }
        }
        expect(
                helper,
                missing.isEmpty(),
                "the running game generates from files that tools/cost_reach.py does not reach, so the cost gate would skip a band"
                        + " that a change to them makes dearer: %s. When the table is only out of date, run tools/py"
                        + " tools/cost_reach.py --table > src/gametest/resources%s",
                missing,
                TABLE);
        expect(helper, kinds.containsAll(KINDS), "the game's side met only %s, expected all of %s", kinds, KINDS);
        Set<Holder<Biome>> unmet = new LinkedHashSet<>(TestLevels.deepcharter(
                        helper.getLevel().getServer(),
                        CampaignCostTest.WINDOWS.getFirst().world())
                .getChunkSource()
                .getGenerator()
                .getBiomeSource()
                .possibleBiomes());
        unmet.removeAll(met);
        List<String> unmetNames = unmet.stream().map(Holder::getRegisteredName).toList();
        expect(
                helper,
                unmetNames.equals(List.of("deepcharter:unbuilt_depth")),
                "biomes met in no window: %s, expected only the unbuilt depth's",
                unmetNames);
        helper.succeed();
    }

    private static boolean reaches(String bands, String band) {
        return bands.equals(EVERY) || Splitter.on(' ').splitToList(bands).contains(band);
    }

    /** The biomes the level's own generator gives a chunk, over every biome cell of the level's rows. */
    private static Set<Holder<Biome>> biomesIn(ServerLevel level) {
        // level-height: a window is a test world cut to a band's rows, and every row it has is asked
        return biomesBetween(level, QuartPos.fromBlock(level.getMinY()), QuartPos.fromBlock(level.getMaxY()));
    }

    /**
     * The biomes whose carvers cut the level: {@code NoiseBasedChunkGenerator} asks for the biome of quart y 0 (26.3,
     * its {@code getBiomeGenerationSettingsForCarver}), whatever rows the level has.
     */
    private static Set<Holder<Biome>> biomesCarvedFrom(ServerLevel level) {
        return biomesBetween(level, 0, 0);
    }

    private static Set<Holder<Biome>> biomesBetween(ServerLevel level, int lowestQuart, int highestQuart) {
        BiomeResolver resolver = level.getChunkSource()
                .getGenerator()
                .getBiomeSource()
                .createUncachedResolver(level.getChunkSource().randomState());
        Set<Holder<Biome>> biomes = new LinkedHashSet<>();
        for (int x = -SAMPLES; x <= SAMPLES; x++) {
            for (int z = -SAMPLES; z <= SAMPLES; z++) {
                for (int y = lowestQuart; y <= highestQuart; y++) {
                    biomes.add(resolver.getNoiseBiome(
                            QuartPos.fromBlock(x * SAMPLE_STEP), y, QuartPos.fromBlock(z * SAMPLE_STEP)));
                }
            }
        }
        return biomes;
    }

    /** The data files of ours, from the namespace down, that the level generates from. */
    private static Set<String> filesOf(ServerLevel level, Set<Holder<Biome>> biomes, Set<String> kinds) {
        Collector collector = new Collector(biomes);
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        collector.walk(level.dimensionTypeRegistration().unwrapKey().orElseThrow());
        // A test that generated here before has filled the generator's memo of every biome's features. Fill it always,
        // so the order of the tests changes nothing.
        generator.validate();
        collector.walk(generator);
        biomes.forEach(collector::walk);
        for (Holder<Biome> biome : biomesCarvedFrom(level)) {
            biome.value().getGenerationSettings().getCarvers().forEach(collector::walk);
        }
        // Every set, not only those possible here: the game asks each of them for every world.
        level.registryAccess()
                .lookupOrThrow(Registries.STRUCTURE_SET)
                .listElements()
                .forEach(collector::walk);
        kinds.addAll(collector.found.keySet());
        Set<String> files = new TreeSet<>();
        collector.found.forEach((directory, ids) -> {
            for (Identifier id : ids) {
                boolean ours = level
                        .getServer()
                        .getResourceManager()
                        .getResourceStack(id.withPath(directory + "/" + id.getPath() + ".json"))
                        .stream()
                        .anyMatch(resource -> resource.sourcePackId().startsWith("deepcharter"));
                if (ours) {
                    files.add(id.getNamespace() + "/" + directory + "/" + id.getPath() + ".json");
                }
            }
        });
        return files;
    }

    /**
     * The committed table: each file to the bands it reaches, split by spaces, {@value #EVERY}, or {@code unplaced}
     * for one the tool finds in no window's world.
     */
    private static Map<String, String> table() throws IOException {
        Map<String, String> table = new TreeMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(CostReachTest.class.getResourceAsStream(TABLE), TABLE),
                StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!line.startsWith("#")) {
                    List<String> fields = Splitter.on('\t').limit(2).splitToList(line);
                    table.put(fields.get(0), fields.get(1));
                }
            }
        }
        return table;
    }

    /** Walks an object graph by its fields and takes down each registry entry and tag in it, by data folder. */
    private static final class Collector {
        /**
         * Where the walk stops: a block, an item and the like is code; a codec, a registry and a level hold the whole
         * game. The biome source names every band's biomes, and {@link #biomesIn} asks it instead. A supplier is a memo
         * of what code worked out: the generator's holds the sorted features of every biome once anything has asked it.
         */
        private static final List<Class<?>> ENDS = List.of(
                Block.class,
                Item.class,
                Fluid.class,
                EntityType.class,
                StateHolder.class,
                Codec.class,
                MapCodec.class,
                HolderOwner.class,
                Level.class,
                BiomeSource.class,
                Supplier.class,
                Class.class);

        private final Set<Holder<Biome>> biomes;
        private final Map<String, Set<Identifier>> found = new TreeMap<>();
        private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Deque<Object> queue = new ArrayDeque<>();

        Collector(Set<Holder<Biome>> biomes) {
            this.biomes = biomes;
        }

        void walk(Object root) {
            add(root);
            while (!queue.isEmpty()) {
                visit(queue.remove());
            }
        }

        private void add(@Nullable Object object) {
            if (object != null && seen.add(object)) {
                queue.add(object);
            }
        }

        private void visit(Object object) {
            switch (object) {
                case Holder.Reference<?> holder -> {
                    if (holder.value() instanceof Biome && !biomes.contains(holder)) {
                        return;
                    }
                    add(holder.key());
                    add(holder.value());
                }
                // Carvers are not the biome's own rows': filesOf asks for them where vanilla does.
                case BiomeGenerationSettings settings -> settings.features().forEach(this::add);
                case ResourceKey<?> key -> note(Registries.elementsDirPath(key.registryKey()), key.identifier());
                case TagKey<?> tag -> note(Registries.tagsDirPath(tag.registry()), tag.location());
                case HolderSet.Named<?> set -> {
                    add(set.key());
                    set.forEach(this::add);
                }
                case Collection<?> collection -> collection.forEach(this::add);
                case Map<?, ?> map ->
                    map.forEach((key, value) -> {
                        add(key);
                        add(value);
                    });
                case Optional<?> optional -> optional.ifPresent(this::add);
                default -> visitFields(object);
            }
        }

        private void note(String directory, Identifier id) {
            found.computeIfAbsent(directory, _ -> new TreeSet<>()).add(id);
        }

        private void visitFields(Object object) {
            Class<?> type = object.getClass();
            if (type.isArray()) {
                if (!type.getComponentType().isPrimitive()) {
                    for (int i = 0; i < Array.getLength(object); i++) {
                        add(Array.get(object, i));
                    }
                }
                return;
            }
            // A lambda is code, and may hold what it was made from.
            if (type.isHidden()
                    || object instanceof Enum<?>
                    || type.getName().startsWith("java.")
                    || ENDS.stream().anyMatch(end -> end.isInstance(object))) {
                return;
            }
            for (Class<?> level = type;
                    level != null && !level.getName().startsWith("java.");
                    level = level.getSuperclass()) {
                for (Field field : level.getDeclaredFields()) {
                    // A feature keeps the tags its code reads in constants.
                    if (!field.getType().isPrimitive()
                            && (!Modifier.isStatic(field.getModifiers()) || field.getType() == TagKey.class)) {
                        field.setAccessible(true);
                        try {
                            add(field.get(object));
                        } catch (IllegalAccessException e) {
                            throw new IllegalStateException("cannot read " + field, e);
                        }
                    }
                }
            }
        }
    }
}
