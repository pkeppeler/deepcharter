package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import it.unimi.dsi.fastutil.bytes.ByteList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * A made-up mine explored as a campaign leaves it (#2292): rock with caves, veins and lava, shafts {@value #DEPTH}
 * blocks deep with side tunnels, gas in its lower half and a find here and there, and in memory only what the scans,
 * the bores and the eyes of those who dug it showed.
 */
public final class XrayMine {
    public static final int DEPTH = 2000;

    /** The rows from one level of side tunnels to the next. */
    private static final int LEVEL = 250;

    private static final int SIDEWAYS = 300;

    /** Blocks between two shafts. */
    private static final int APART = 220;

    /** How much of its width a pod crosses between two scans, as the recorder has it. */
    private static final int SCANS_A_WIDTH = 8;

    private static final int EYE_RANGE = 48;

    /** Rays from one place in a cave, and in a bore, whose walls are near. */
    private static final int CAVE_RAYS = 1500;

    private static final int BORE_RAYS = 60;

    /** Cubes held unpacked while they are filled in. */
    private static final int OPEN = 12_000;

    // The numbers in the cubes.
    static final short ROCK = 1;
    static final short OPEN_SPACE = 2;
    static final short VISITED = 3;
    static final short LAVA = 4;
    static final short CREWS = 5;
    static final short FIRST_ORE = 6;

    private static final int ORES = 8;
    static final short GAS = FIRST_ORE + ORES;
    static final short FIND = GAS + 1;

    /** One block in so many of the rock is gas from half the depth on, as in the layers there, and a find anywhere. */
    private static final int GAS_IN = 15;

    private static final int FIND_IN = 40_000;

    public static final XrayPalette PALETTE = palette();

    private final SimplexNoise caves = new SimplexNoise(RandomSource.create(1));
    private final SimplexNoise rough = new SimplexNoise(RandomSource.create(2));
    private final LongOpenHashSet dug = new LongOpenHashSet();
    private final Long2ObjectLinkedOpenHashMap<short[]> open = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectOpenHashMap<byte[]> packed = new Long2ObjectOpenHashMap<>();
    private final RandomSource random = RandomSource.create(3);
    private int travelled;

    private XrayMine() {}

    private static XrayPalette palette() {
        byte[] codes = new byte[FIND + 1];
        byte[] marks = new byte[codes.length];
        codes[ROCK] = XrayPalette.ROCK;
        codes[OPEN_SPACE] = XrayPalette.CAVE;
        codes[VISITED] = XrayPalette.TUNNEL;
        codes[LAVA] = XrayPalette.LAVA;
        codes[CREWS] = XrayPalette.CREW;
        // The scanner's marks for the ores, which the theme holds in the game.
        IntList colours = IntList.of(
                0xFF7C8594,
                0xFFC2702C,
                0xFFB4C0D0,
                0xFFFFD21E, // colour-ok: made-up ground
                0xFFD8C0FF,
                0xFF2EF0C8,
                0xFFC8243E, // colour-ok: made-up ground
                0xFF4A7CFF,
                0xFFB4E05A,
                0xFFFFF0A0); // colour-ok: made-up ground
        codes[GAS] = XrayPalette.GAS;
        marks[GAS] = ORES;
        codes[FIND] = XrayPalette.FIND;
        marks[FIND] = ORES + 1;
        for (int ore = 0; ore < ORES; ore++) {
            codes[FIRST_ORE + ore] = XrayPalette.ORE;
            marks[FIRST_ORE + ore] = (byte) ore;
        }
        return new XrayPalette(ByteList.of(codes), ByteList.of(marks), colours);
    }

    /**
     * A mine of {@code shafts} shafts, each scanned at {@code tier} on the way, and {@code mates} more that a
     * crewmate dug. With {@code box} the last of the player's shafts was scanned all round, as the best scanner does.
     */
    public static XrayMine of(int shafts, int mates, int tier, boolean box) {
        XrayMine mine = new XrayMine();
        for (int shaft = 0; shaft < shafts + mates; shaft++) {
            boolean crews = shaft >= shafts;
            // Off the edge of the cells the veins lie in, which a scan along it would miss.
            int x = (shaft % 4) * APART + 2;
            int z = (shaft / 4) * APART + 2;
            boolean round = box && shaft == shafts - 1;
            mine.shaft(x, z, shaft, crews ? CREWS : VISITED, tier, round);
        }
        mine.open.forEach(mine::pack);
        mine.open.clear();
        return mine;
    }

    private void pack(long section, short[] cells) {
        packed.put(section, ExploredProbe.packed(cells));
    }

    /** What the numbers in the cubes stand for, from 1 on, for a map that holds this mine. */
    public static List<Reading> readings() {
        List<Reading> readings = new ArrayList<>(List.of(
                new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState()),
                Reading.OPEN,
                Reading.VISITED,
                ExploredProbe.lava(),
                Reading.VISITED));
        for (int ore = 0; ore < ORES; ore++) {
            readings.add(new Reading(Reading.Kind.ORE, Blocks.GOLD_ORE.defaultBlockState()));
        }
        readings.add(new Reading(Reading.Kind.GAS, Blocks.AIR.defaultBlockState()));
        readings.add(new Reading(Reading.Kind.FIND, Blocks.GOLD_BLOCK.defaultBlockState()));
        return readings;
    }

    public int cubes() {
        return packed.size();
    }

    public long bytes() {
        return packed.values().stream().mapToLong(cube -> cube.length).sum();
    }

    public int travelled() {
        return travelled;
    }

    public List<Long> sections() {
        return new ArrayList<>(packed.keySet());
    }

    /** The cells of the cube {@code section}, to be unpacked on any thread, or empty when nothing is known there. */
    public Optional<Supplier<short[]>> cube(long section) {
        return Optional.ofNullable(packed.get(section)).map(bytes -> () -> ExploredSection.unpack(bytes));
    }

    /** Digs a tunnel on from {@code at} by one more block, and answers the cube it lies in. */
    public long dig(BlockPos at) {
        long section = SectionPos.asLong(at);
        short[] cells = cube(section).map(Supplier::get).orElseGet(() -> new short[ExploredSection.BLOCKS]);
        cells[ExploredSection.index(at.getX(), at.getY(), at.getZ())] = VISITED;
        pack(section, cells);
        return section;
    }

    private void shaft(int x, int z, int number, short space, int tier, boolean box) {
        ScanArea area = ScannerTuning.DEFAULT.area(tier);
        for (int y = 0; y > -DEPTH; y--) {
            step(x, y, z, false, number % 2 == 0, space, area, box);
            if (y % LEVEL == -LEVEL / 2) {
                boolean alongX = (number + y / LEVEL) % 2 == 0;
                int way = random.nextBoolean() ? 1 : -1;
                for (int far = 1; far <= SIDEWAYS; far++) {
                    step(x + (alongX ? way * far : 0), y, z + (alongX ? 0 : way * far), true, alongX, space, area, box);
                }
            }
        }
    }

    /** One block of the way, in the middle of a bore 3 blocks wide. */
    private void step(int x, int y, int z, boolean level, boolean alongX, short space, ScanArea area, boolean box) {
        travelled++;
        boolean cave = isCave(x, y, z);
        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                int px = x + (level && alongX ? 0 : a);
                int py = level ? y + b : y;
                int pz = z + (level ? (alongX ? a : 0) : b);
                dug.add(BlockPos.asLong(px, py, pz));
                set(px, py, pz, space);
            }
        }
        if (box ? travelled % (area.halfWidth() / 2) == 0 : travelled % (area.columns() / SCANS_A_WIDTH) == 0) {
            scan(x, y, z, alongX, area, box);
        }
        look(x, y, z, cave ? CAVE_RAYS : BORE_RAYS);
    }

    private void scan(int x, int y, int z, boolean alongX, ScanArea area, boolean box) {
        int wide = area.halfWidth();
        int deep = box ? wide : 0;
        for (int up = -area.down(); up <= area.up(); up++) {
            for (int a = -wide; a <= wide; a++) {
                for (int b = -deep; b <= deep; b++) {
                    see(x + (alongX ? a : b), y + up, z + (alongX ? b : a));
                }
            }
        }
    }

    /** Casts rays as a player's eyes do, block by block, to the first rock. */
    private void look(int x, int y, int z, int rays) {
        for (int i = 0; i < rays; i++) {
            double up = 2 * random.nextDouble() - 1;
            double round = 2 * Math.PI * random.nextDouble();
            double flat = Math.sqrt(1 - up * up);
            for (int far = 1; far < EYE_RANGE; far++) {
                int px = x + (int) Math.round(far * flat * Math.cos(round));
                int py = y + (int) Math.round(far * up);
                int pz = z + (int) Math.round(far * flat * Math.sin(round));
                short seen = see(px, py, pz);
                if (seen != OPEN_SPACE && seen != VISITED && seen != CREWS) {
                    break;
                }
            }
        }
    }

    /** Remembers the block and answers it. What a player dug or walked stays theirs. */
    private short see(int x, int y, int z) {
        if (y > 0) {
            return ROCK;
        }
        short[] cells = cells(x, y, z);
        int index = ExploredSection.index(x, y, z);
        if (cells[index] == 0) {
            cells[index] = dug.contains(BlockPos.asLong(x, y, z)) ? OPEN_SPACE : ground(x, y, z);
        }
        return cells[index];
    }

    private void set(int x, int y, int z, short number) {
        cells(x, y, z)[ExploredSection.index(x, y, z)] = number;
    }

    private short[] cells(int x, int y, int z) {
        long section = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        short[] cells = open.getAndMoveToLast(section);
        if (cells == null) {
            byte[] bytes = packed.remove(section);
            cells = bytes == null ? new short[ExploredSection.BLOCKS] : ExploredSection.unpack(bytes);
            open.putAndMoveToLast(section, cells);
            if (open.size() > OPEN) {
                long first = open.firstLongKey();
                pack(first, open.removeFirst());
            }
        }
        return cells;
    }

    private boolean isCave(int x, int y, int z) {
        double shape = caves.get(x / 90.0, y / 45.0, z / 90.0);
        return shape > 0.5 && shape + 0.25 * rough.get(x / 14.0, y / 10.0, z / 14.0) > 0.68;
    }

    private short ground(int x, int y, int z) {
        if (isCave(x, y, z)) {
            return Math.floorMod(y, LEVEL) < 14 ? LAVA : OPEN_SPACE;
        }
        // One vein in some cells of 5 blocks, up to 2 blocks from its middle: about one block in 30.
        int cx = Math.floorDiv(x, 5);
        int cy = Math.floorDiv(y, 5);
        int cz = Math.floorDiv(z, 5);
        long hash = mixed(BlockPos.asLong(cx, cy, cz));
        if ((hash & 3) == 0) {
            int dx = Math.floorMod(x, 5) - 2;
            int dy = Math.floorMod(y, 5) - 2;
            int dz = Math.floorMod(z, 5) - 2;
            if (dx * dx + dy * dy + dz * dz <= 2) {
                return (short) (FIRST_ORE + Math.min(ORES - 1, -y * 5 / DEPTH + (int) (hash >>> 8 & 3)));
            }
        }
        long own = mixed(BlockPos.asLong(x, y, z));
        if (Math.floorMod(own, FIND_IN) == 0) {
            return FIND;
        }
        return y < -DEPTH / 2 && Math.floorMod(own >> 20, GAS_IN) == 0 ? GAS : ROCK;
    }

    private static long mixed(long place) {
        long hash = place * 0x9E3779B97F4A7C15L;
        hash ^= hash >>> 29;
        hash *= 0xBF58476D1CE4E5B9L;
        return hash ^ hash >>> 32;
    }
}
