package io.github.pkeppeler.deepcharter.test;

import com.sun.management.ThreadMXBean;
import io.github.pkeppeler.deepcharter.layer.SharedSectionMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import org.jspecify.annotations.Nullable;

/** The light engine's section map copies in kilobytes, and a copy never changes afterwards (#1175, ADR 0308). */
public final class SharedSectionMapTest {
    /** The sections of a campaign column, and about as many columns as one pilot loads. */
    private static final int SECTIONS = 147;

    private static final int COLUMNS_A_SIDE = 48;
    /** A copy of vanilla's map of this many sections is 6 MB. Half a MB is the least that is humongous in any heap. */
    private static final long COPY_BYTES = 512 * 1024;

    /** Vanilla's storage map as the game builds it, so the test passes through the mixin. */
    private static final class Storage extends DataLayerStorageMap<Storage> {
        Storage(Long2ObjectOpenHashMap<DataLayer> map) {
            super(map);
        }

        @Override
        public Storage copy() {
            return new Storage(map.clone());
        }
    }

    @GameTest
    public void aCopyOfTheGamesMapAllocatesLittle(GameTestHelper helper) {
        Storage storage = new Storage(new Long2ObjectOpenHashMap<>());
        DataLayer light = new DataLayer(7);
        for (int x = 0; x < COLUMNS_A_SIDE; x++) {
            for (int z = 0; z < COLUMNS_A_SIDE; z++) {
                for (int y = 0; y < SECTIONS; y++) {
                    storage.setLayer(SectionPos.asLong(x, y, z), light);
                }
            }
        }
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        Storage copy = storage.copy();
        storage.setLayer(SectionPos.asLong(3, 3, 3), new DataLayer(1)); // the write after a copy pays for its part
        long spent = threads.getCurrentThreadAllocatedBytes() - before;
        helper.assertTrue(
                spent < COPY_BYTES, Component.literal("a copy and the next write allocated " + spent + " bytes"));
        helper.assertTrue(
                copy.getLayer(SectionPos.asLong(3, 3, 3)) == light,
                Component.literal("the copy changed with the map it was made from"));
        helper.succeed();
    }

    @GameTest
    public void everyCopyKeepsWhatItHeld(GameTestHelper helper) {
        Random random = new Random(1175);
        SharedSectionMap<String> map = new SharedSectionMap<>();
        Long2ObjectOpenHashMap<String> plain = new Long2ObjectOpenHashMap<>();
        List<SharedSectionMap<String>> copies = new ArrayList<>();
        List<Long2ObjectOpenHashMap<String>> plainCopies = new ArrayList<>();
        for (int step = 0; step < 20_000; step++) {
            // Columns on both sides of zero and 64 apart, so some share a part.
            long section = SectionPos.asLong(
                    random.nextInt(4) - 2 + 32 * random.nextInt(3), random.nextInt(8) - 4, random.nextInt(4) - 2);
            String value = "step " + step;
            @Nullable String was;
            @Nullable String is;
            if (random.nextInt(3) == 0) {
                was = plain.remove(section);
                is = map.remove(section);
            } else {
                was = plain.put(section, value);
                is = map.put(section, value);
            }
            helper.assertTrue(Objects.equals(is, was), Component.literal("what step " + step + " took the place of"));
            if (step % 500 == 0) {
                copies.add(map.clone());
                plainCopies.add(plain.clone());
            }
        }
        copies.add(map);
        plainCopies.add(plain);
        for (int i = 0; i < copies.size(); i++) {
            same(helper, copies.get(i), plainCopies.get(i), "copy " + i);
        }
        // A copy that is written to leaves the map it came from alone.
        SharedSectionMap<String> written = map.clone();
        plain.keySet().forEach((long section) -> written.put(section, "other"));
        same(helper, map, plain, "the map whose copy was written to");
        helper.succeed();
    }

    private static void same(
            GameTestHelper helper, SharedSectionMap<String> map, Long2ObjectOpenHashMap<String> plain, String what) {
        helper.assertValueEqual(map.size(), plain.size(), Component.literal("the size of " + what));
        for (long section : plain.keySet()) {
            helper.assertTrue(map.containsKey(section), Component.literal(what + " lacks a section"));
            helper.assertTrue(
                    Objects.equals(map.get(section), plain.get(section)), Component.literal("a section of " + what));
        }
    }
}
