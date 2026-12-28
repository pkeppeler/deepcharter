package io.github.pkeppeler.deepcharter.test;

import com.sun.management.ThreadMXBean;
import io.github.pkeppeler.deepcharter.layer.SharedSectionMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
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
        DataLayer dark = new DataLayer(1);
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
        // The first write after a copy pays for its part, and the rest of the column for nothing more.
        for (int y = 0; y < SECTIONS; y++) {
            storage.setLayer(SectionPos.asLong(3, y, 3), dark);
        }
        long spent = threads.getCurrentThreadAllocatedBytes() - before;
        helper.assertTrue(
                spent < COPY_BYTES,
                Component.literal("a copy and a column written after it allocated " + spent + " bytes"));
        helper.assertTrue(
                copy.getLayer(SectionPos.asLong(3, 3, 3)) == light,
                Component.literal("the copy changed with the map it was made from"));
        helper.succeed();
    }

    /** Inherited, and right as they are: putAll puts one by one, the others only size the empty table. */
    private static final Set<String> INHERITED = Set.of("putAll", "trim", "ensureCapacity");

    /** An inherited method would read or write the empty table of the class above and say nothing. */
    @GameTest
    public void noMethodUsesTheEmptyTableInSilence(GameTestHelper helper) {
        List<String> missing = new ArrayList<>();
        for (Method method : Long2ObjectOpenHashMap.class.getMethods()) {
            boolean ofTheMap = method.getDeclaringClass() == Long2ObjectOpenHashMap.class
                    || (method.getName().equals("defaultReturnValue") && method.getParameterCount() == 1);
            if (!ofTheMap || method.isBridge() || INHERITED.contains(method.getName())) {
                continue;
            }
            boolean declared = Arrays.stream(SharedSectionMap.class.getDeclaredMethods())
                    .anyMatch(ours -> ours.getName().equals(method.getName())
                            && Arrays.equals(ours.getParameterTypes(), method.getParameterTypes()));
            if (!declared) {
                missing.add(method.toString());
            }
        }
        helper.assertTrue(missing.isEmpty(), Component.literal("SharedSectionMap inherits " + missing));
        SharedSectionMap<String> map = new SharedSectionMap<>();
        map.putAll(new Long2ObjectOpenHashMap<>(new long[] {9}, new String[] {"nine"}));
        map.ensureCapacity(64);
        map.trim();
        helper.assertTrue("nine".equals(map.get(9)), Component.literal("putAll did not put"));
        helper.assertValueEqual(map.toString(), "1 sections", Component.literal("the map in a log line"));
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

    /** Copies read beside the writer: with a write that reaches a shared part, the first few already differ. */
    private static final int COPIES_READ = 1_000;

    /** What the light thread published, and what it held at that moment. */
    private record Published(Storage copy, Long2ObjectOpenHashMap<DataLayer> held) {}

    /** The storage's writer, as the light engine's thread: it changes some sections, publishes a copy, and goes on. */
    private static final class Writer extends Thread {
        /** Few columns, so nearly every batch writes to parts the last copy still shares. */
        private static final int COLUMNS = 3;

        private volatile boolean stop;
        private volatile Published last =
                new Published(new Storage(new Long2ObjectOpenHashMap<>()), new Long2ObjectOpenHashMap<>());

        Writer() {
            super("shared-section-map-writer");
            setDaemon(true);
        }

        @Override
        public void run() {
            Random random = new Random(1175);
            Storage updating = new Storage(new Long2ObjectOpenHashMap<>());
            Long2ObjectOpenHashMap<DataLayer> held = new Long2ObjectOpenHashMap<>();
            while (!stop) {
                for (int change = 0; change < 40; change++) {
                    long section = section(random.nextInt(COLUMNS * COLUMNS * SECTIONS));
                    if (random.nextInt(4) == 0) {
                        updating.removeLayer(section);
                        held.remove(section);
                    } else {
                        DataLayer light = new DataLayer(random.nextInt(16));
                        updating.setLayer(section, light);
                        held.put(section, light);
                    }
                }
                updating.clearCache();
                Storage copy = updating.copy();
                copy.disableCache();
                last = new Published(copy, held.clone());
            }
        }

        static long section(int index) {
            int column = index / SECTIONS;
            return SectionPos.asLong(column % COLUMNS, index % SECTIONS, column / COLUMNS);
        }
    }

    /** The race the other cases cannot see: this thread reads what was published while the writer goes on. */
    @GameTest
    public void aPublishedCopyHoldsWhileTheWriterGoesOn(GameTestHelper helper) {
        Writer writer = new Writer();
        writer.start();
        int copies = 0;
        Published before = writer.last;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try {
            while (copies < COPIES_READ) {
                helper.assertTrue(writer.isAlive(), Component.literal("the writer died after " + copies + " copies"));
                helper.assertTrue(
                        System.nanoTime() < deadline, Component.literal("only " + copies + " copies read in 10 s"));
                Published published = writer.last;
                if (published == before) {
                    Thread.onSpinWait();
                    continue;
                }
                before = published;
                copies++;
                for (int index = 0; index < Writer.COLUMNS * Writer.COLUMNS * SECTIONS; index++) {
                    long section = Writer.section(index);
                    helper.assertTrue(
                            published.copy().getLayer(section)
                                    == published.held().get(section),
                            Component.literal("published copy " + copies + " changed while the writer went on"));
                }
            }
        } finally {
            writer.stop = true;
        }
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
