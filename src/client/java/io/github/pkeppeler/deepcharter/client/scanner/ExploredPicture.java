package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.layer.LatticeLook;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * One view of the explored map (#2264) as one texture, in screen pixels, drawn again only when what it shows changes.
 *
 * <p>A cut is {@link #THICKNESS} blocks thick: of the blocks in line, open space is drawn over ore and ore over rock
 * ({@link Reading.Kind#drawOrder}). Explored space outside the cut, up to {@link #OUTLINE_REACH} blocks off, is an
 * outline. Under a pixel a block a pixel is open space when any block in it is, so a tunnel never drops out, and ore is
 * drawn as rock.
 *
 * <p>The pod's present scan is drawn over what is remembered where it lies in the cut, cell for cell as the cockpit
 * shows it, and what is only remembered is darker.
 */
final class ExploredPicture implements ClientExplored.Watcher {
    private static final int HALF_CUT = 4;
    static final int THICKNESS = 2 * HALF_CUT + 1;
    static final int OUTLINE_REACH = 32;

    /** Outlined cells side by side whose depths differ by more than this are two tunnels, with an edge between. */
    private static final int OUTLINE_STEP = 6;

    /** Open blocks in a column that make it as bright as it gets: a shaft through two layers. */
    private static final double BRIGHTEST = 400;

    /** Over any column's count of blocks: marks one the player has been in. */
    private static final int VISITED = 1 << 16;

    /** Blocks of a column that the player has been in, from which it is a shaft: more than a few tunnels crossing. */
    private static final int SHAFT = 12;

    /**
     * The most pieces worked out in one drawing, the nearest to the middle first. A new cut of a large map has
     * thousands: the rest follow in the next frames, so no frame waits for them all.
     */
    private static final int PIECES_A_DRAWING = 192;

    /** While cubes arrive the picture is drawn again for them this often at the most. */
    private static final long ARRIVALS_NANOS = 100_000_000;

    /** The most drawn cells kept: far over the blocks of one look at one size. */
    private static final int MAX_CELLS = 4096;

    /** The side of a square of {@link #outlineAt}. */
    private static final int SQUARE = 4;

    private static final int SEVERAL = -1;

    /** Pixels a block under which the crew's ground is coloured through and through. */
    private static final double MIN_HATCHED = 3;

    /** Pixels from one dash to the next in the outline of a tunnel that only the crew knows; half of them are line. */
    private static final int DASH = 8;

    /** The fewest outlined cells that are drawn: less is a glimpse, not a place. */
    private static final int MIN_CELLS = 12;

    /** How much of the label colour lies over open space, of 255. */
    private static final int SPACE_LIFT = 56;

    /** Half the height of a label, in screen pixels at the largest GUI scale played. */
    private static final int LABEL_HALF_HEIGHT = 16;

    /** The four ways to a cell's neighbours, across and down. */
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static final int NOTHING = 0;
    private static final int ROCK = Reading.ROCK_ORDER;
    private static final int ORE = Reading.MARK_ORDER;
    private static final int SPACE = Reading.SPACE_ORDER;

    /** Whether a block at {@code depth} lies in the cut at {@code cut}. */
    static boolean inCut(int depth, int cut) {
        return Math.abs(depth - cut) <= HALF_CUT;
    }

    /** Whether the crew's ground has slanted lines at {@code scale}, and not one colour all over. */
    static boolean isHatched(Scale scale) {
        // Lines over smaller cells would leave most of a tunnel plain and dot the rest.
        return scale.pixelsABlock() >= MIN_HATCHED;
    }

    /** What a picture shows. The middle is in blocks and need not be whole. */
    record Shot(
            boolean allDepths,
            boolean outlines,
            int cut,
            double across,
            double down,
            Scale scale,
            int width,
            int height,
            ScannerLook look) {
        int reach() {
            return outlines ? OUTLINE_REACH : HALF_CUT;
        }

        /** The place at the picture's left edge. */
        double left() {
            return across - width / 2.0 / scale.pixelsABlock();
        }

        /** The place at the picture's top edge. */
        double top() {
            return down - height / 2.0 / scale.pixelsABlock();
        }

        /** Whether any of the chunk {@code column} lies in the picture, seen from above. */
        boolean holds(long column) {
            int x = ChunkPos.getX(column) << 4;
            int z = ChunkPos.getZ(column) << 4;
            return x + 16 >= left()
                    && z + 16 >= top()
                    && x <= left() + width / scale.pixelsABlock()
                    && z <= top() + height / scale.pixelsABlock();
        }
    }

    /** A size on screen: {@code pixels} for {@code blocks}, one of which is 1. */
    record Scale(int pixels, int blocks) {
        /** Farthest first. Up to a texture's own 16 pixels, and twice that. */
        static final List<Scale> LADDER = List.of(
                new Scale(1, 8),
                new Scale(1, 4),
                new Scale(1, 2),
                new Scale(1, 1),
                new Scale(2, 1),
                new Scale(3, 1),
                new Scale(4, 1),
                new Scale(6, 1),
                new Scale(8, 1),
                new Scale(12, 1),
                new Scale(16, 1),
                new Scale(32, 1));

        double pixelsABlock() {
            return (double) pixels / blocks;
        }
    }

    /**
     * The distance to write beside the outline {@code number}: at the screen pixel ({@code x}, {@code y}), or near the
     * outline's {@code box}.
     */
    record Label(int x, int y, int distance, ScreenRectangle box, int number) {}

    /** A shaft seen from above, at a screen pixel of the picture, and whether it goes on over and under the cut. */
    record Shaft(int x, int y, boolean up, boolean down) {}

    /**
     * One 16 by 16 piece of a cut: for each cell its reading and that one's depth, and the outline's depth or 0 and
     * whether that is of space only the crew knows.
     */
    @SuppressWarnings("ArrayRecordComponent") // never compared
    private record Tile(short[] readings, short[] depths, byte[] outlines, boolean[] crews) {}

    private final Identifier id;
    private final MapPlane plane;
    private @Nullable DynamicTexture texture;
    private @Nullable Shot shown;
    private List<Label> labels = List.of();
    private List<Shaft> shafts = List.of();

    /**
     * The outline that lies in each square of {@link #SQUARE} pixels, by its number, 0 for none and {@link #SEVERAL}
     * for more than one.
     */
    private int[] outlineAt = new int[0];

    /** The scan drawn over the map, when one lies in the cut. */
    private Optional<ScanSlice> live = Optional.empty();

    /** Whether something has arrived that the picture shows. */
    private boolean stale;

    /** Whether pieces of the present cut are still to be worked out. */
    private boolean partial;

    private long drawnAt;

    /** The picture as it is composed, row by row. */
    private int[] canvas = new int[0];

    private int drawings;
    private int tilesMade;

    /** The pieces of the present cut, by {@link ChunkPos#pack}; each is dropped when a cube behind it arrives. */
    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();

    /** A remembered cell as it is drawn, by reading and tint, at one size and look. */
    private final Long2ObjectOpenHashMap<int[]> cells = new Long2ObjectOpenHashMap<>();

    /** A scanned one. */
    private final Map<LiveCell, int[]> liveCells = new HashMap<>();

    private record LiveCell(Cell cell, BlockState state, LatticeLook zone, int tint) {}

    /** The milliseconds the last drawing took, without its upload to the graphics card. */
    private double lastMillis;

    ExploredPicture(MapPlane plane) {
        this.id = Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "explored_" + plane.name().toLowerCase(Locale.ROOT));
        this.plane = plane;
    }

    Identifier id() {
        return id;
    }

    List<Label> labels() {
        return labels;
    }

    /** Whether of all outlines only {@code number} may lie in {@code box}, in the picture's pixels. */
    boolean hasNoOther(ScreenRectangle box, int number) {
        return !anySquare(box, found -> found != 0 && found != number);
    }

    /** Whether the outline {@code number} may lie in {@code box}. */
    boolean has(ScreenRectangle box, int number) {
        return anySquare(box, found -> found == number || found == SEVERAL);
    }

    private boolean anySquare(ScreenRectangle box, IntPredicate wanted) {
        Shot shot = Objects.requireNonNull(shown, "a picture with labels is shown");
        int columns = shot.width() / SQUARE + 1;
        int right = Math.min(box.right(), shot.width() - 1) / SQUARE;
        int bottom = Math.min(box.bottom(), shot.height() - 1) / SQUARE;
        for (int row = Math.max(0, box.top()) / SQUARE; row <= bottom; row++) {
            for (int column = Math.max(0, box.left()) / SQUARE; column <= right; column++) {
                if (wanted.test(outlineAt[row * columns + column])) {
                    return true;
                }
            }
        }
        return false;
    }

    List<Shaft> shafts() {
        return shafts;
    }

    /** How often the picture has been drawn, and how many pieces were worked out for it. */
    // test-seam: the test of a large map counts the work a change costs
    int[] work() {
        return new int[] {drawings, tilesMade};
    }

    /** The cube at {@code corner} has arrived or changed: only the piece before it is worked out again. */
    @Override
    public void arrived(BlockPos corner) {
        Shot shot = shown;
        if (shot == null) {
            return;
        }
        stale |= shot.allDepths();
        int depth = plane.depth(corner);
        if (depth <= shot.cut() + shot.reach() && depth + 15 >= shot.cut() - shot.reach()) {
            tiles.remove(ChunkPos.pack(plane.across(corner) >> 4, plane.down(corner) >> 4));
            stale = true;
        }
    }

    /** The map is of another level now. */
    @Override
    public void forget() {
        tiles.clear();
        stale = true;
    }

    /** The colour drawn at a pixel. */
    // test-seam: the test of the scan's frame reads that no ore is covered
    int pixel(int x, int y) {
        return Objects.requireNonNull(texture, "a picture that was shown")
                .getPixels()
                .getPixel(x, y);
    }

    /** How often the picture has been drawn: what follows from it holds while this does not change. */
    int drawings() {
        return drawings;
    }

    double lastMillis() {
        return lastMillis;
    }

    /**
     * A block of the cut, as it is drawn: where it is, what it reads as, whether the scanner shows it now, and whether
     * only the crew explored it.
     */
    record Seen(BlockPos pos, Cell cell, BlockState state, boolean live, boolean crews) {}

    /** What the map remembers of the block at {@code pos}, or empty when it knows nothing of it. */
    static Optional<Seen> remembered(BlockPos pos) {
        short[] cells = ClientExplored.cells(SectionPos.asLong(pos));
        int number = cells == null ? 0 : cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())];
        return number == 0 ? Optional.empty() : Optional.of(remembered(pos, number));
    }

    private static Seen remembered(BlockPos pos, int number) {
        Reading reading = ClientExplored.reading(number);
        return new Seen(pos, ClientExplored.cell(reading), reading.state(), false, ClientExplored.isCrews(number));
    }

    /** What is drawn at the place ({@code across}, {@code down}) of the cut, or empty where nothing is known. */
    Optional<Seen> at(int across, int down) {
        Shot shot = shown;
        if (shot == null || shot.allDepths()) {
            return Optional.empty();
        }
        if (live.isPresent()) {
            ScanSlice scan = live.get();
            BlockPos pos = plane.pos(across, down, plane.depth(scan.origin()));
            int ahead = scan.facing().getAxisDirection().getStep() * (across - plane.across(scan.origin()));
            int up = pos.getY() - scan.origin().getY();
            if (scan.area().contains(ahead, up)) {
                return Optional.of(new Seen(pos, scan.cell(ahead, up), scan.state(ahead, up), true, false));
            }
        }
        Tile tile = tiles.get(ChunkPos.pack(across >> 4, down >> 4));
        int cell = ((down & 15) << 4) | (across & 15);
        if (tile == null || tile.readings()[cell] == 0) {
            return Optional.empty();
        }
        return Optional.of(remembered(plane.pos(across, down, tile.depths()[cell]), tile.readings()[cell]));
    }

    /**
     * The open space only the crew knows whose outline is drawn at the place ({@code across}, {@code down}) of the cut,
     * or empty where none is.
     */
    Optional<BlockPos> crewsOutline(int across, int down) {
        Shot shot = shown;
        Tile tile = tiles.get(ChunkPos.pack(across >> 4, down >> 4));
        if (shot == null || shot.allDepths() || tile == null) {
            return Optional.empty();
        }
        int x = (int) ((across + 0.5 - shot.left()) * shot.scale().pixelsABlock());
        int y = (int) ((down + 0.5 - shot.top()) * shot.scale().pixelsABlock());
        if (x < 0 || x >= shot.width() || y < 0 || y >= shot.height()) {
            return Optional.empty();
        }
        if (outlineAt[y / SQUARE * (shot.width() / SQUARE + 1) + x / SQUARE] == 0) {
            return Optional.empty();
        }
        int cell = ((down & 15) << 4) | (across & 15);
        int number = tile.readings()[cell];
        if (number != 0 && ClientExplored.order(number) == SPACE) {
            // Space of the cut is an outline only where the scan of now shows its own plane instead.
            return ClientExplored.isCrews(number)
                    ? Optional.of(plane.pos(across, down, tile.depths()[cell]))
                    : Optional.empty();
        }
        return tile.crews()[cell] && tile.outlines()[cell] != 0
                ? Optional.of(plane.pos(across, down, shot.cut() + tile.outlines()[cell]))
                : Optional.empty();
    }

    void release() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(id);
            texture = null;
        }
        shown = null;
        tiles.clear();
        cells.clear();
        liveCells.clear();
        canvas = new int[0];
        ClientExplored.unwatch(this);
    }

    /**
     * Draws {@code shot} into the texture, unless it is there already, with {@code scan} over it where that lies in the
     * cut. Render thread.
     */
    void show(Shot shot, Optional<ScanSlice> scan) {
        Shot before = shown;
        Optional<ScanSlice> over = scan.filter(
                slice -> plane == MapPlane.along(slice.facing()) && inCut(plane.depth(slice.origin()), shot.cut()));
        boolean sameScan = over.isPresent() == live.isPresent()
                && over.map(slice -> live.filter(slice::sameReading).isPresent())
                        .orElse(true);
        boolean due = partial || (stale && System.nanoTime() - drawnAt >= ARRIVALS_NANOS);
        if (shot.equals(before) && sameScan && !due) {
            return;
        }
        long start = System.nanoTime();
        if (before == null || before.cut() != shot.cut() || before.outlines() != shot.outlines()) {
            tiles.clear();
        }
        if (before == null
                || !before.look().equals(shot.look())
                || !before.scale().equals(shot.scale())
                || cells.size() + liveCells.size() > MAX_CELLS) {
            cells.clear();
            liveCells.clear();
        }
        if (texture == null || before == null || before.width() != shot.width() || before.height() != shot.height()) {
            if (texture != null) {
                Minecraft.getInstance().getTextureManager().release(id);
            }
            texture = new DynamicTexture(() -> "deepcharter " + id.getPath(), shot.width(), shot.height(), true);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
        if (before == null) {
            // Here and not where it is made: a map that comes back from under another screen was released meanwhile.
            ClientExplored.watch(this);
        }
        shown = shot;
        live = over;
        stale = false;
        partial = false;
        drawings++;
        // Composed here and copied once: a call into the image for each pixel cost most of a drawing.
        int[] image = canvas.length == shot.width() * shot.height() ? canvas : new int[shot.width() * shot.height()];
        canvas = image;
        Arrays.fill(image, 0);
        labels = List.of();
        shafts = List.of();
        if (shot.allDepths()) {
            columns(image, shot);
        } else {
            new Grid(shot).draw(image);
        }
        if (plane == MapPlane.ABOVE && shot.scale().blocks() == 1) {
            shafts = shafts(shot);
        }
        copy(image, texture.getPixels());
        lastMillis = (System.nanoTime() - start) / 1.0e6;
        texture.upload();
        drawnAt = System.nanoTime();
    }

    private static void copy(int[] argb, NativeImage image) {
        IntBuffer out = image.getPixelBytes().order(ByteOrder.nativeOrder()).asIntBuffer();
        for (int i = 0; i < argb.length; i++) {
            argb[i] = ARGB.toABGR(argb[i]);
        }
        out.put(argb);
    }

    /** The shafts in the picture, each by the middle of its columns. */
    private List<Shaft> shafts(Shot shot) {
        double scale = shot.scale().pixelsABlock();
        double left = shot.left();
        double upper = shot.top();
        // The columns of shafts, each with 1 for "goes up" and 2 for "goes down".
        Long2IntOpenHashMap found = new Long2IntOpenHashMap();
        ClientExplored.columns().long2ObjectEntrySet().forEach(entry -> {
            if (!shot.holds(entry.getLongKey())) {
                return;
            }
            int x0 = ChunkPos.getX(entry.getLongKey()) << 4;
            int z0 = ChunkPos.getZ(entry.getLongKey()) << 4;
            ExploredGround.Column column = entry.getValue();
            for (int i = 0; i < 256; i++) {
                int ways = (column.visitedTops()[i] > shot.cut() + HALF_CUT ? 1 : 0)
                        + (column.visitedLows()[i] < shot.cut() - HALF_CUT ? 2 : 0);
                int x = x0 + (i & 15);
                int z = z0 + (i >> 4);
                if (column.visited()[i] >= SHAFT && ways > 0 && (shot.allDepths() || isSpace(x, z))) {
                    found.put(ChunkPos.pack(x, z), ways);
                }
            }
        });
        List<Shaft> all = new ArrayList<>();
        while (!found.isEmpty()) {
            long start = found.keySet().iterator().nextLong();
            int ways = found.remove(start);
            LongArrayList group = new LongArrayList(new long[] {start});
            long x = 0;
            long z = 0;
            for (int i = 0; i < group.size(); i++) {
                int atX = ChunkPos.getX(group.getLong(i));
                int atZ = ChunkPos.getZ(group.getLong(i));
                x += atX;
                z += atZ;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    long next = ChunkPos.pack(atX + side.getStepX(), atZ + side.getStepZ());
                    if (found.get(next) == ways) {
                        found.remove(next);
                        group.add(next);
                    }
                }
            }
            all.add(new Shaft(
                    (int) (((double) x / group.size() + 0.5 - left) * scale),
                    (int) (((double) z / group.size() + 0.5 - upper) * scale),
                    (ways & 1) != 0,
                    (ways & 2) != 0));
        }
        return all;
    }

    private boolean isSpace(int across, int down) {
        return at(across, down).filter(seen -> seen.cell() instanceof Cell.Air).isPresent();
    }

    /**
     * From above, all depths: a column the player has been in is bright, a cave beside it dim, and both are coloured by
     * how deep its first open block lies ({@link #depthColour}).
     */
    private static void columns(int[] image, Shot shot) {
        double scale = shot.scale().pixelsABlock();
        double left = shot.left();
        double upper = shot.top();
        int size = shot.scale().pixels();
        int[] open = new int[shot.width() * shot.height()];
        int[] tops = new int[open.length];
        boolean[] crews = new boolean[open.length];
        ClientExplored.columns().long2ObjectEntrySet().forEach(entry -> {
            if (!shot.holds(entry.getLongKey())) {
                return;
            }
            int x0 = ChunkPos.getX(entry.getLongKey()) << 4;
            int z0 = ChunkPos.getZ(entry.getLongKey()) << 4;
            for (int i = 0; i < 256; i++) {
                int known = entry.getValue().known()[i];
                if (known == 0) {
                    continue;
                }
                int px = (int) Math.floor((x0 + (i & 15) - left) * scale);
                int py = (int) Math.floor((z0 + (i >> 4) - upper) * scale);
                int been = entry.getValue().visited()[i];
                int value = been > 0 ? VISITED + been : 1 + entry.getValue().open()[i];
                int top = entry.getValue().tops()[i];
                boolean theirs = ClientExplored.isCrews(entry.getLongKey(), entry.getValue(), i);
                for (int y = Math.max(0, py); y < Math.min(shot.height(), py + size); y++) {
                    for (int x = Math.max(0, px); x < Math.min(shot.width(), px + size); x++) {
                        int at = y * shot.width() + x;
                        if (value > open[at]) {
                            open[at] = value;
                            tops[at] = top;
                            crews[at] = theirs;
                        }
                    }
                }
            }
        });
        int rock = shot.look().airColor();
        int highest = ClientExplored.highestSpace();
        for (int i = 0; i < open.length; i++) {
            if (open[i] > 0) {
                // 1 is ground seen with nothing open under it. Where the player has been is drawn over any cave, and a
                // shaft brighter than a tunnel; a cave stays dim however deep it is.
                double share = Math.min(1, Math.sqrt((open[i] > VISITED ? open[i] - VISITED : open[i]) / BRIGHTEST));
                int alpha = open[i] == 1 ? 20 : (int) (open[i] > VISITED ? 170 + 85 * share : 40 + 70 * share);
                float deep = open[i] == 1
                        ? 1
                        : (float) (highest - tops[i]) / Math.max(1, highest - ClientExplored.lowestSpace());
                int colour = depthColour(shot.look().explored(), deep);
                image[i] = ScannerMap.over(ARGB.color(alpha, colour), rock); // colour-ok: a theme colour, thinned
                if (crews[i]) {
                    hatch(image, shot, i % shot.width(), i / shot.width(), 1);
                }
            }
        }
    }

    /**
     * Lays the slanting lines of the crew's ground over {@code count} pixels from ({@code x}, {@code y}) on. They stay
     * where they are in the world as the view is panned.
     */
    private static void hatch(int[] image, Shot shot, int x, int y, int count) {
        ScannerLook.Explored look = shot.look().explored();
        int gap = isHatched(shot.scale()) ? look.crewHatchPixels() : 1;
        int width = Math.max(1, gap / 4);
        long first = worldPixel(shot) + x + y;
        for (int i = 0; i < count; i++) {
            if (Math.floorMod(first + i, gap) < width) {
                int at = y * shot.width() + x + i;
                image[at] = ScannerMap.over(look.crewHatchColor(), image[at]);
            }
        }
    }

    /** Where the picture's top left lies in the world, in pixels across and down together: a pattern counts from it. */
    private static long worldPixel(Shot shot) {
        double scale = shot.scale().pixelsABlock();
        return Math.round(shot.left() * scale) + Math.round(shot.top() * scale);
    }

    /** The colour of open space {@code deep} of the way from the highest known to the lowest. */
    static int depthColour(ScannerLook.Explored look, float deep) {
        return deep < 0.5f
                ? ARGB.srgbLerp(2 * deep, look.shallowColor(), look.middleColor())
                : ARGB.srgbLerp(2 * deep - 1, look.middleColor(), look.deepColor());
    }

    /** Works out the piece ({@code across}, {@code down}), in 16s, of the cut. */
    private Tile tile(Shot shot, int across, int down) {
        tilesMade++;
        int cut = shot.cut();
        int reach = shot.reach();
        Tile tile = new Tile(new short[256], new short[256], new byte[256], new boolean[256]);
        int[] rank = new int[256];
        int[] off = new int[256];
        for (int cube : ClientExplored.pieces(plane).getOrDefault(ChunkPos.pack(across, down), new IntArrayList())) {
            if (cube < (cut - reach) >> 4 || cube > (cut + reach) >> 4) {
                continue;
            }
            BlockPos corner = plane.pos(across << 4, down << 4, cube << 4);
            short[] cells = ClientExplored.cells(SectionPos.asLong(corner));
            if (cells == null) {
                continue;
            }
            for (int depth = Math.max(cut - reach, cube << 4);
                    depth <= Math.min(cut + reach, (cube << 4) + 15);
                    depth++) {
                int from = Math.abs(depth - cut);
                for (int i = 0; i < 256; i++) {
                    int a = i & 15;
                    int d = i >> 4;
                    int index = switch (plane) {
                        case WEST_EAST -> ExploredSection.index(a, 15 - d, depth);
                        case NORTH_SOUTH -> ExploredSection.index(depth, 15 - d, a);
                        case ABOVE -> ExploredSection.index(a, depth, d);
                    };
                    short number = cells[index];
                    if (number == 0) {
                        continue;
                    }
                    int kind = ClientExplored.order(number);
                    if (from > HALF_CUT) {
                        if (kind != ROCK
                                && kind != ORE
                                && (tile.outlines()[i] == 0 || from < Math.abs(tile.outlines()[i]))) {
                            tile.outlines()[i] = (byte) (depth - cut);
                            tile.crews()[i] = ClientExplored.isCrews(number);
                        }
                    } else if (kind > rank[i] || (kind == rank[i] && from < off[i])) {
                        rank[i] = kind;
                        off[i] = from;
                        tile.readings()[i] = number;
                        tile.depths()[i] = (short) depth;
                    }
                }
            }
        }
        return tile;
    }

    /** The cut as cells on screen: a block each, or under a pixel a block a pixel each. */
    private final class Grid {
        private final Shot shot;
        private final int blocks;
        private final int size;
        /** The block column and row at the grid's top left, and where that is in the picture. */
        private final int left;

        private final int top;
        private final int xOff;
        private final int yOff;
        private final int columns;
        private final int rows;
        private final byte[] rank;
        private final short[] reading;
        private final short[] depth;
        private final byte[] outline;

        /** Whether {@link #outline} is of space only the crew knows. */
        private final boolean[] crews;

        /** The place in the scan of the cell drawn, from 1, or 0 where only the memory is. */
        private final int[] scanned;

        /** Whether {@link #outline} is of open space within the cut that the scan's own plane does not show. */
        private final boolean[] beside;

        /** Whether the scan shows more than plain rock or open space in a cell, which a line must not cover. */
        private final boolean[] marked;

        /** The depth that outlines are measured from: the scan's own where there is one, else the cut. */
        private final int from;

        private int lastNumber;
        private int lastY;
        private LatticeLook lastZone = LatticeLook.HOME;
        private int[] lastDrawn = new int[0];

        Grid(Shot shot) {
            this.shot = shot;
            this.blocks = shot.scale().blocks();
            this.size = shot.scale().pixels();
            double scale = shot.scale().pixelsABlock();
            double leftEdge = shot.left();
            double topEdge = shot.top();
            this.left = Math.floorDiv((int) Math.floor(leftEdge), blocks) * blocks;
            this.top = Math.floorDiv((int) Math.floor(topEdge), blocks) * blocks;
            this.xOff = (int) Math.round((left - leftEdge) * scale);
            this.yOff = (int) Math.round((top - topEdge) * scale);
            this.columns = shot.width() / size + 2;
            this.rows = shot.height() / size + 2;
            this.rank = new byte[columns * rows];
            this.reading = new short[rank.length];
            this.depth = new short[rank.length];
            this.outline = new byte[rank.length];
            this.crews = new boolean[rank.length];
            this.scanned = new int[live.isPresent() ? rank.length : 0];
            this.beside = new boolean[scanned.length];
            this.marked = new boolean[scanned.length];
            this.from = live.map(scan -> plane.depth(scan.origin())).orElse(shot.cut());
        }

        void draw(int[] image) {
            workOut(pieces()).forEach((long key) -> splat(key));
            live.ifPresent(this::scan);
            for (int i = 0; i < rank.length; i++) {
                if (rank[i] != NOTHING) {
                    stamp(image, i);
                }
            }
            outlines(image);
        }

        /** Works out the pieces that are not yet, as many as one drawing may, and answers those that are. */
        private LongArrayList workOut(LongArrayList pieces) {
            LongArrayList ready = new LongArrayList(pieces.size());
            LongArrayList missing = new LongArrayList();
            for (long key : pieces) {
                (tiles.containsKey(key) ? ready : missing).add(key);
            }
            if (missing.size() > PIECES_A_DRAWING) {
                missing.sort((one, other) -> Integer.compare(far(one), far(other)));
                missing.size(PIECES_A_DRAWING);
                partial = true;
            }
            for (long key : missing) {
                tiles.put(key, tile(shot, ChunkPos.getX(key), ChunkPos.getZ(key)));
            }
            ready.addAll(missing);
            return ready;
        }

        /** How many pieces {@code piece} is from the middle of the picture. */
        private int far(long piece) {
            return Math.max(
                    Math.abs(ChunkPos.getX(piece) - ((int) Math.floor(shot.across()) >> 4)),
                    Math.abs(ChunkPos.getZ(piece) - ((int) Math.floor(shot.down()) >> 4)));
        }

        /** The pieces that some cube near enough the cut has something in, and that lie in the picture. */
        private LongArrayList pieces() {
            LongArrayList pieces = new LongArrayList();
            int across0 = left >> 4;
            int across1 = (left + columns * blocks) >> 4;
            int down0 = top >> 4;
            int down1 = (top + rows * blocks) >> 4;
            int depth0 = (shot.cut() - shot.reach()) >> 4;
            int depth1 = (shot.cut() + shot.reach()) >> 4;
            ClientExplored.pieces(plane).long2ObjectEntrySet().fastForEach(entry -> {
                int a = ChunkPos.getX(entry.getLongKey());
                int d = ChunkPos.getZ(entry.getLongKey());
                if (a >= across0
                        && a <= across1
                        && d >= down0
                        && d <= down1
                        && entry.getValue().intStream().anyMatch(cube -> cube >= depth0 && cube <= depth1)) {
                    pieces.add(entry.getLongKey());
                }
            });
            return pieces;
        }

        /**
         * Lays the scan over what is remembered: under a pixel a block, the cell that comes first in a cut. Remembered
         * open space beside the scan's plane becomes an outline, with its distance from that plane.
         */
        private void scan(ScanSlice scan) {
            ScanArea area = scan.area();
            for (int up = area.up(); up >= -area.down(); up--) {
                for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                    int across = plane.across(scan.origin())
                            + ahead * scan.facing().getAxisDirection().getStep();
                    int at = cell(
                            Math.floorDiv(across - left, blocks),
                            Math.floorDiv(-1 - (scan.origin().getY() + up) - top, blocks));
                    if (at < 0) {
                        continue;
                    }
                    int order = switch (scan.cell(ahead, up)) {
                        case Cell.Air _ -> SPACE;
                        case Cell.Rock _, Cell.LavaNear _ -> ROCK;
                        case Cell.Ore _, Cell.Lava _, Cell.Gas _, Cell.FindGlint _, Cell.Find _ ->
                            blocks > 1 ? ROCK : ORE;
                    };
                    int off = depth[at] - from;
                    if (scanned[at] == 0 && rank[at] == SPACE && off != 0) {
                        outline[at] = (byte) off;
                        crews[at] = ClientExplored.isCrews(reading[at]);
                        beside[at] = true;
                    }
                    marked[at] |=
                            !(scan.cell(ahead, up) instanceof Cell.Rock || scan.cell(ahead, up) instanceof Cell.Air);
                    if (scanned[at] == 0 || order > rank[at]) {
                        rank[at] = (byte) order;
                        scanned[at] = 1 + (area.up() - up) * area.columns() + ahead + area.halfWidth();
                    }
                }
            }
        }

        private int[] drawnNow(ScanSlice scan, int place) {
            ScanArea area = scan.area();
            int ahead = place % area.columns() - area.halfWidth();
            int up = area.up() - place / area.columns();
            Cell cell = scan.cell(ahead, up);
            BlockState state = scan.state(ahead, up);
            int y = scan.origin().getY() + up;
            LatticeLook zone = LatticeLook.of(state, BlockPos.of(scan.posLong(ahead, up)));
            boolean space = cell instanceof Cell.Air;
            return liveCells.computeIfAbsent(
                    new LiveCell(cell, state, zone, ScannerTint.quantise(RockTint.of(state, y))),
                    any -> space ? space() : ScannerMap.drawn(shot.look(), cell, state, zone, y, size));
        }

        /** A cell of open space, lighter than on the scanner: there all round it is known, here most is not. */
        private int[] space() {
            ScannerLook look = shot.look();
            int[] air = new int[size * size];
            Arrays.fill(
                    air,
                    ScannerMap.over(
                            ARGB.color(SPACE_LIFT, look.rulerLabelColor()), // colour-ok: a theme colour, thinned
                            look.airColor()));
            return air;
        }

        private int[] darker(int[] cell) {
            return Arrays.stream(cell)
                    .map(argb -> ScannerMap.over(shot.look().explored().rememberedShadeColor(), argb))
                    .toArray();
        }

        private void splat(long piece) {
            int across = ChunkPos.getX(piece);
            int down = ChunkPos.getZ(piece);
            Tile tile = tiles.get(piece);
            for (int i = 0; i < 256; i++) {
                int at = cell(
                        Math.floorDiv((across << 4) + (i & 15) - left, blocks),
                        Math.floorDiv((down << 4) + (i >> 4) - top, blocks));
                if (at < 0) {
                    continue;
                }
                // The scan lies in the cut and an outline does not, so the distance from either has the same sign.
                int off = tile.outlines()[i] == 0 ? 0 : tile.outlines()[i] + shot.cut() - from;
                if (off != 0 && (outline[at] == 0 || Math.abs(off) < Math.abs(outline[at]))) {
                    outline[at] = (byte) off;
                    crews[at] = tile.crews()[i];
                }
                short number = tile.readings()[i];
                if (number == 0) {
                    continue;
                }
                int kind = ClientExplored.order(number);
                if (blocks > 1 && kind == ORE) {
                    kind = ROCK;
                }
                if (kind > rank[at]) {
                    rank[at] = (byte) kind;
                    reading[at] = number;
                    depth[at] = tile.depths()[i];
                }
            }
        }

        private int y(int at) {
            return plane.isUpright() ? -1 - (top + at / columns * blocks) : depth[at];
        }

        /** How the cell {@code at} is drawn: most often as the one before it. */
        private int[] remembered(int at) {
            int y = y(at);
            int number = reading[at];
            LatticeLook zone = LatticeLook.hasLooks(y)
                    ? LatticeLook.of(ClientExplored.reading(number).state(), pos(at))
                    : LatticeLook.HOME;
            if (number != lastNumber || y != lastY || zone != lastZone) {
                lastDrawn = remembered(number, y, zone);
                lastNumber = number;
                lastY = y;
                lastZone = zone;
            }
            return lastDrawn;
        }

        private BlockPos pos(int at) {
            return plane.pos(left + at % columns * blocks, top + at / columns * blocks, depth[at]);
        }

        private int[] remembered(int number, int y, LatticeLook zone) {
            Reading of = ClientExplored.reading(number);
            if (of.kind().isSpace()) {
                return cells.computeIfAbsent(0, any -> darker(space()));
            }
            boolean plain = blocks > 1 && of.kind().drawOrder() == ORE;
            long tint = ScannerTint.quantise(RockTint.of(of.state(), y)) & ((1L << 24) - 1);
            long key = (plain ? 1L << 62 : 0) | (long) zone.ordinal() << 56 | (long) number << 24 | tint;
            return cells.computeIfAbsent(
                    key,
                    any -> darker(
                            plain
                                    ? new int[] {shot.look().rockColor()}
                                    : ScannerMap.drawn(
                                            shot.look(), ClientExplored.cell(of), of.state(), zone, y, size)));
        }

        private void stamp(int[] image, int at) {
            int[] drawn = isScanned(at) ? drawnNow(live.get(), scanned[at] - 1) : remembered(at);
            int x0 = pixelX(at);
            int y0 = pixelY(at);
            int from = Math.max(0, -x0);
            int count = Math.min(size, shot.width() - x0) - from;
            for (int dy = Math.max(0, -y0); count > 0 && dy < size && y0 + dy < shot.height(); dy++) {
                System.arraycopy(drawn, dy * size + from, image, (y0 + dy) * shot.width() + x0 + from, count);
                if (!isScanned(at) && ClientExplored.isCrews(reading[at])) {
                    hatch(image, shot, x0 + from, y0 + dy, count);
                }
            }
        }

        private boolean isScanned(int at) {
            return live.isPresent() && scanned[at] != 0;
        }

        /** Whether the outline of {@code at} shows: not under the cut's own open space, nor under the scan's. */
        private boolean outlined(int at) {
            return outline[at] != 0 && rank[at] < SPACE;
        }

        /** Whether the space outlined at {@code at} goes on at its neighbour ({@code dx}, {@code dy}). */
        private boolean goesOn(int at, int dx, int dy) {
            int other = beside(at, dx, dy);
            // Out of the frame, or into what the scan shows open, the space itself is drawn.
            if (other >= 0 && isScanned(at) && beside[at] && rank[other] == SPACE) {
                return true;
            }
            return other < 0 || (outline[other] != 0 && Math.abs(outline[other] - outline[at]) <= OUTLINE_STEP);
        }

        private void outlines(int[] image) {
            outlineAt = new int[(shot.width() / SQUARE + 1) * (shot.height() / SQUARE + 1)];
            boolean[] seen = new boolean[rank.length];
            List<Label> found = new ArrayList<>();
            int[] queue = new int[rank.length];
            for (int start = 0; start < rank.length; start++) {
                if (!outlined(start) || seen[start]) {
                    continue;
                }
                int head = 0;
                int tail = 0;
                queue[tail++] = start;
                seen[start] = true;
                while (head < tail) {
                    int at = queue[head++];
                    for (int[] side : SIDES) {
                        int next = beside(at, side[0], side[1]);
                        if (next >= 0
                                && !seen[next]
                                && outlined(next)
                                && Integer.signum(outline[next]) == Integer.signum(outline[at])
                                && Math.abs(outline[next] - outline[at]) <= OUTLINE_STEP) {
                            seen[next] = true;
                            queue[tail++] = next;
                        }
                    }
                }
                int shown = 0;
                for (int cell = 0; cell < tail; cell++) {
                    shown += inPicture(queue[cell]) ? 1 : 0;
                }
                if (shown < MIN_CELLS) {
                    continue;
                }
                int number = found.size() + 1;
                for (int cell = 0; cell < tail; cell++) {
                    outline(image, queue[cell]);
                    mark(queue[cell], number);
                }
                found.add(label(queue, tail, number));
            }
            // The nearest first: the screen gives each the best place that those before it left.
            found.sort(Comparator.comparingInt(label -> Math.abs(label.distance())));
            labels = List.copyOf(found);
        }

        /** Notes the outline {@code number} in the squares that the cell {@code at} lies in. */
        private void mark(int at, int number) {
            int squares = shot.width() / SQUARE + 1;
            for (int y = Math.max(0, pixelY(at)) / SQUARE;
                    y <= Math.min(shot.height() - 1, pixelY(at) + size - 1) / SQUARE;
                    y++) {
                for (int x = Math.max(0, pixelX(at)) / SQUARE;
                        x <= Math.min(shot.width() - 1, pixelX(at) + size - 1) / SQUARE;
                        x++) {
                    int square = y * squares + x;
                    outlineAt[square] = outlineAt[square] == 0 || outlineAt[square] == number ? number : SEVERAL;
                }
            }
        }

        /** The cell at ({@code column}, {@code row}) of the grid, or -1 past it. */
        private int cell(int column, int row) {
            return column < 0 || column >= columns || row < 0 || row >= rows ? -1 : row * columns + column;
        }

        /** The cell ({@code dx}, {@code dy}) from {@code at}, or -1 past the grid. */
        private int beside(int at, int dx, int dy) {
            return cell(at % columns + dx, at / columns + dy);
        }

        /** Where the cell {@code at} begins in the picture, across. */
        private int pixelX(int at) {
            return xOff + at % columns * size;
        }

        /** As {@link #pixelX}, down. */
        private int pixelY(int at) {
            return yOff + at / columns * size;
        }

        private boolean inPicture(int at) {
            int x = pixelX(at);
            int y = pixelY(at);
            return x >= 0 && x < shot.width() && y >= 0 && y < shot.height();
        }

        /**
         * One label for the space of the first {@code count} cells of {@code cells}: right of it, at the row in the
         * middle of what shows, past every cell that a line of text there would lie on, with the distance of the
         * part it stands beside.
         */
        private Label label(int[] cells, int count, int number) {
            int top = shot.height();
            int bottom = 0;
            int leftmost = shot.width();
            int rightmost = 0;
            for (int i = 0; i < count; i++) {
                if (inPicture(cells[i])) {
                    int y = pixelY(cells[i]);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    leftmost = Math.min(leftmost, pixelX(cells[i]));
                    rightmost = Math.max(rightmost, pixelX(cells[i]));
                }
            }
            int middle = (top + bottom) / 2;
            int right = 0;
            int beside = cells[0];
            for (int i = 0; i < count; i++) {
                int y = pixelY(cells[i]);
                int x = pixelX(cells[i]) + size;
                if (inPicture(cells[i]) && Math.abs(y - middle) <= LABEL_HALF_HEIGHT && x > right) {
                    right = x;
                    beside = cells[i];
                }
            }
            ScreenRectangle box = new ScreenRectangle(leftmost, top, rightmost + size - leftmost, bottom + size - top);
            return new Label(right, middle, outline[beside], box, number);
        }

        private void outline(int[] image, int at) {
            int line = Math.max(1, size / 8);
            // On rock a faint line is lost in the texture, so there it is nearly solid whatever its distance.
            int far = 230 - 170 * (Math.abs(outline[at]) - HALF_CUT) / (OUTLINE_REACH - HALF_CUT);
            int alpha = rank[at] == ROCK ? Math.max(far, 210) : far;
            int colour =
                    crews[at] ? shot.look().explored().crewColor() : shot.look().rulerLabelColor();
            if (!isScanned(at)) {
                fill(
                        image,
                        at,
                        0,
                        0,
                        size,
                        size,
                        false,
                        ARGB.color(alpha / 6, colour)); // colour-ok: a theme colour, thinned
            } else if (marked[at] && size <= 2 * line) {
                // The line would cover the whole cell, and with it the ore or the lava the scan shows.
                return;
            }
            for (int[] side : SIDES) {
                if (!goesOn(at, side[0], side[1])) {
                    fill(
                            image,
                            at,
                            side[0] > 0 ? size - line : 0,
                            side[1] > 0 ? size - line : 0,
                            side[0] == 0 ? size : line,
                            side[1] == 0 ? size : line,
                            crews[at],
                            ARGB.color(alpha, colour)); // colour-ok: a theme colour, thinned
                }
            }
        }

        private void fill(int[] image, int at, int x, int y, int width, int height, boolean dashed, int argb) {
            long world = worldPixel(shot);
            int x0 = pixelX(at) + x;
            int y0 = pixelY(at) + y;
            for (int py = Math.max(0, y0); py < Math.min(shot.height(), y0 + height); py++) {
                for (int px = Math.max(0, x0); px < Math.min(shot.width(), x0 + width); px++) {
                    if (dashed && Math.floorMod(world + px + py, DASH) >= DASH / 2) {
                        continue;
                    }
                    int under = image[py * shot.width() + px];
                    image[py * shot.width() + px] =
                            ScannerMap.over(argb, under == 0 ? shot.look().frameColor() : under);
                }
            }
        }
    }
}
