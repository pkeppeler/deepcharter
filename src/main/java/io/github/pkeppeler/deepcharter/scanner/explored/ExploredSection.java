package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import it.unimi.dsi.fastutil.HashCommon;
import java.nio.ByteBuffer;
import java.util.function.Supplier;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jspecify.annotations.Nullable;

/**
 * What a player remembers of one 16-block cube: a reading's number for each block, {@link ReadingTable#UNKNOWN} for one
 * they never saw. It is held unpacked while the player is near and packed otherwise: 8 KB against about a hundred
 * bytes, as a scan leaves one plane of a cube known and the rest blank.
 */
public final class ExploredSection {
    public static final int BLOCKS = 16 * 16 * 16;

    /** The numbers, y then z then x; null while packed. Exactly one of the two is set. */
    private short @Nullable [] open;

    private byte @Nullable [] packed;

    /** The game time a scan or a step last touched the cube: the oldest go first when a map is full. */
    private long seenAt;

    /**
     * The {@link #mark} of what the last scan all round showed of this cube, or 0 when it is not known to be as that
     * scan left it. It is not saved.
     */
    private long scanMark;

    ExploredSection(long seenAt) {
        this.open = new short[BLOCKS];
        this.seenAt = seenAt;
    }

    ExploredSection(byte[] packed, long seenAt) {
        this.packed = packed;
        this.seenAt = seenAt;
    }

    public static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    long seenAt() {
        return seenAt;
    }

    void touch(long gameTime) {
        seenAt = gameTime;
    }

    long scanMark() {
        return scanMark;
    }

    void scanMark(long mark) {
        scanMark = mark;
    }

    /** A number that differs for cells that differ, all but surely. */
    static long mark(short[] cells) {
        long mark = 1;
        for (short cell : cells) {
            mark = HashCommon.mix(mark + cell);
        }
        return mark;
    }

    /** The cells to read and write: the cube's own while it is unpacked, else a copy for {@link #repack}. */
    short[] cells() {
        return open == null ? readable(bytes()) : open;
    }

    /** Packs {@code cells} in place of a packed cube's own, and answers how many bytes it grew. */
    int repack(short[] cells) {
        int before = packedSize();
        packed = pack(cells);
        return packed.length - before;
    }

    boolean isOpen() {
        return open != null;
    }

    int get(int index) {
        return open()[index];
    }

    /** Writes a cell on its own. The cube is no longer as the last scan all round left it, so the next one reads it. */
    void set(int index, int number) {
        open()[index] = (short) number;
        scanMark = 0;
    }

    private short[] open() {
        if (open == null) {
            throw new IllegalStateException("a packed section is unpacked before it is read");
        }
        return open;
    }

    /** Unpacks a packed cube, and answers the size it was packed to. */
    int unpack() {
        byte[] bytes = bytes();
        open = readable(bytes);
        packed = null;
        return bytes.length;
    }

    /**
     * The cells of {@code bytes}. Damaged bytes, which only a damaged file leaves, are logged and read as a cube never
     * seen: this runs on the server's tick.
     */
    static short[] readable(byte[] bytes) {
        try {
            return unpack(bytes);
        } catch (IllegalArgumentException e) {
            DeepCharter.LOGGER.error("A damaged piece of an explored map is dropped", e);
            return new short[BLOCKS];
        }
    }

    /** Packs an unpacked cube, and answers its packed size. */
    int pack() {
        packed = pack(open());
        open = null;
        return packed.length;
    }

    /** The packed form of the cube as it is, open or not. */
    byte[] packedNow() {
        return open == null ? bytes() : pack(open);
    }

    /** The size of a packed cube. */
    int packedSize() {
        return bytes().length;
    }

    /** Whether any block of a packed cube has the reading {@code number}. */
    boolean packedHolds(int number) {
        ByteBuffer bytes = ByteBuffer.wrap(bytes());
        int count = bytes.getShort();
        for (int i = 0; i < count; i++) {
            if (bytes.getShort() == number) {
                return true;
            }
        }
        return false;
    }

    /** Whether any block of the cube has the reading {@code number}, packed or not: it stays as it is. */
    boolean holds(int number) {
        if (open == null) {
            return packedHolds(number);
        }
        for (short cell : open) {
            if (cell == number) {
                return true;
            }
        }
        return false;
    }

    /** The cube as it is now, which another thread may read and pack. */
    Snapshot snapshot() {
        if (open == null) {
            return Snapshot.of(bytes(), seenAt);
        }
        short[] cells = open.clone();
        return new Snapshot(() -> pack(cells), seenAt);
    }

    private byte[] bytes() {
        if (packed == null) {
            throw new IllegalStateException("a section is open or packed, never neither");
        }
        return packed;
    }

    /** A cube as it was at one moment: how to get its packed bytes, which takes a moment for one that was unpacked. */
    record Snapshot(Supplier<byte[]> packed, long seenAt) {
        static Snapshot of(byte[] packed, long seenAt) {
            return new Snapshot(() -> packed, seenAt);
        }
    }

    /**
     * The packed form, which is also the saved one: the count of different numbers in the cube, those numbers, two
     * bytes each, then the deflated cells, each the place of its number in that list, one byte each up to 256 of them
     * and two past that.
     */
    static byte[] pack(short[] cells) {
        short[] places = new short[ReadingTable.MAX + 1];
        short[] local = new short[BLOCKS];
        int count = 0;
        for (short cell : cells) {
            if (places[cell] == 0) {
                local[count++] = cell;
                places[cell] = (short) count;
            }
        }
        boolean wide = count > 256;
        ByteBuffer raw = ByteBuffer.allocate(wide ? 2 * BLOCKS : BLOCKS);
        for (short cell : cells) {
            int place = places[cell] - 1;
            if (wide) {
                raw.putShort((short) place);
            } else {
                raw.put((byte) place);
            }
        }
        // The worst case of deflate is a few bytes over its input.
        ByteBuffer out = ByteBuffer.allocate(2 + 2 * count + raw.capacity() + 64);
        out.putShort((short) count);
        for (int i = 0; i < count; i++) {
            out.putShort(local[i]);
        }
        try (Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true)) {
            deflater.setInput(raw.flip());
            deflater.finish();
            deflater.deflate(out);
            if (!deflater.finished()) {
                throw new IllegalStateException("a packed section outgrew its buffer");
            }
        }
        byte[] packed = new byte[out.position()];
        out.flip().get(packed);
        return packed;
    }

    /** The cells of a packed cube. Throws {@link IllegalArgumentException} when {@code packed} is not one. */
    public static short[] unpack(byte[] packed) {
        try (Inflater inflater = new Inflater(true)) {
            ByteBuffer in = ByteBuffer.wrap(packed);
            int count = in.getShort();
            if (count < 1 || count > BLOCKS) {
                throw new IllegalArgumentException("a packed section holds 1 to " + BLOCKS + " readings, not " + count);
            }
            short[] local = new short[count];
            for (int i = 0; i < count; i++) {
                local[i] = in.getShort();
            }
            boolean wide = count > 256;
            ByteBuffer raw = ByteBuffer.allocate(wide ? 2 * BLOCKS : BLOCKS);
            inflater.setInput(in);
            inflater.inflate(raw);
            if (raw.hasRemaining()) {
                throw new IllegalArgumentException("a packed section is cut short");
            }
            raw.flip();
            short[] cells = new short[BLOCKS];
            for (int i = 0; i < BLOCKS; i++) {
                cells[i] = local[wide ? raw.getShort() : raw.get() & 0xFF];
            }
            return cells;
        } catch (DataFormatException | RuntimeException e) {
            throw new IllegalArgumentException("not a packed section", e);
        }
    }

    /**
     * A packed cube with each reading's number {@code n} made {@code numbers[n]}, without unpacking its cells. Throws
     * {@link RuntimeException} when {@code packed} names a number that {@code numbers} does not hold.
     */
    public static byte[] renumber(byte[] packed, int[] numbers) {
        ByteBuffer bytes = ByteBuffer.wrap(packed.clone());
        int count = bytes.getShort(0);
        for (int i = 1; i <= count; i++) {
            bytes.putShort(2 * i, (short) numbers[bytes.getShort(2 * i)]);
        }
        return bytes.array();
    }
}
