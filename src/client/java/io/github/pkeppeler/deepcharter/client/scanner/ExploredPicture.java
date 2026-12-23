package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * One view of the explored map (#2264) as one texture, in screen pixels, drawn again only when what it shows changes.
 *
 * <p>A cut is {@link #THICKNESS} blocks thick: of the blocks in line, ore is drawn over open space and open space over
 * rock. Explored space outside the cut, up to {@link #OUTLINE_REACH} blocks off, is an outline. Under a pixel a block
 * a pixel is open space when any block in it is, so a tunnel never drops out, and ore is drawn as rock.
 */
final class ExploredPicture {
    private static final int HALF_CUT = 4;
    static final int THICKNESS = 2 * HALF_CUT + 1;
    static final int OUTLINE_REACH = 32;

    /** Outlined cells side by side whose depths differ by more than this are two tunnels, with an edge between. */
    private static final int OUTLINE_STEP = 6;

    /** Open blocks in a column that make it as bright as it gets: a shaft through two layers. */
    private static final double BRIGHTEST = 400;

    /** Over any column's count of blocks: marks one the player has been in. */
    private static final int VISITED = 1 << 16;

    /** The fewest outlined cells that are drawn: less is a glimpse, not a place. */
    private static final int MIN_CELLS = 12;

    /** How much of the label colour lies over open space, of 255. */
    private static final int SPACE_LIFT = 56;

    /** Half the height of a label, in screen pixels at the largest GUI scale played. */
    private static final int LABEL_HALF_HEIGHT = 16;

    private static final int NOTHING = 0;
    private static final int ROCK = 1;
    private static final int SPACE = 2;
    private static final int ORE = 3;

    /** What a picture shows. The middle is in blocks and need not be whole. */
    record Shot(
            MapPlane plane,
            boolean allDepths,
            boolean outlines,
            boolean oreFirst,
            int cut,
            double across,
            double down,
            Scale scale,
            int width,
            int height,
            int revision,
            ScannerLook look) {}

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

    /** The distance written beside an outline, at a screen pixel of the picture, and how many cells it is of. */
    record Label(int x, int y, int distance, boolean front, int cells) {}

    /** One 16 by 16 piece of a cut: for each cell its reading and that one's depth, and the outline's depth or 0. */
    @SuppressWarnings("ArrayRecordComponent") // never compared
    private record Tile(short[] readings, short[] depths, byte[] outlines) {}

    private final Identifier id;
    private @Nullable DynamicTexture texture;
    private @Nullable Shot shown;
    private List<Label> labels = List.of();

    /** The pieces of the present cut, by {@link ChunkPos#pack}; dropped when the cut moves or a cube arrives. */
    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();

    /** A drawn cell by reading, height and size, for one look. */
    private final Long2ObjectOpenHashMap<int[]> cells = new Long2ObjectOpenHashMap<>();

    /** The milliseconds the last drawing took. */
    private double lastMillis;

    ExploredPicture(MapPlane plane) {
        this.id = Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "explored_" + plane.name().toLowerCase(Locale.ROOT));
    }

    Identifier id() {
        return id;
    }

    List<Label> labels() {
        return labels;
    }

    double lastMillis() {
        return lastMillis;
    }

    /** A block of the cut, as it is drawn: where it is, and what was last seen there. */
    record Seen(BlockPos pos, Reading reading) {}

    /** What is drawn at the place ({@code across}, {@code down}) of the cut, or empty where nothing is known. */
    Optional<Seen> at(int across, int down) {
        Tile tile = tiles.get(ChunkPos.pack(across >> 4, down >> 4));
        int cell = ((down & 15) << 4) | (across & 15);
        if (shown == null || shown.allDepths() || tile == null || tile.readings()[cell] == 0) {
            return Optional.empty();
        }
        return Optional.of(new Seen(
                shown.plane().pos(across, down, tile.depths()[cell]), ClientExplored.reading(tile.readings()[cell])));
    }

    void release() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(id);
            texture = null;
        }
        shown = null;
        tiles.clear();
        cells.clear();
    }

    /** Draws {@code shot} into the texture, unless it is there already. Render thread. */
    void show(Shot shot) {
        Shot before = shown;
        if (shot.equals(before)) {
            return;
        }
        long start = System.nanoTime();
        if (before == null
                || before.revision() != shot.revision()
                || before.cut() != shot.cut()
                || before.oreFirst() != shot.oreFirst()) {
            tiles.clear();
        }
        if (before == null || !before.look().equals(shot.look())) {
            cells.clear();
        }
        if (texture == null || before == null || before.width() != shot.width() || before.height() != shot.height()) {
            if (texture != null) {
                Minecraft.getInstance().getTextureManager().release(id);
            }
            texture = new DynamicTexture(() -> "deepcharter " + id.getPath(), shot.width(), shot.height(), true);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
        shown = shot;
        NativeImage image = texture.getPixels();
        image.fillRect(0, 0, shot.width(), shot.height(), 0);
        labels = List.of();
        if (shot.allDepths()) {
            columns(image, shot);
        } else {
            new Grid(shot).draw(image);
        }
        texture.upload();
        lastMillis = (System.nanoTime() - start) / 1.0e6;
    }

    /**
     * From above, all depths: a column the player has been in is bright, a cave beside it dim, and both
     * are coloured by how deep its first
     * open block lies: from the top of what is explored, gold, by green to blue at the bottom.
     */
    private static void columns(NativeImage image, Shot shot) {
        double scale = shot.scale().pixelsABlock();
        double left = shot.across() - shot.width() / 2.0 / scale;
        double upper = shot.down() - shot.height() / 2.0 / scale;
        int size = shot.scale().pixels();
        int[] open = new int[shot.width() * shot.height()];
        int[] tops = new int[open.length];
        int[] span = {Integer.MAX_VALUE, Integer.MIN_VALUE};
        ClientExplored.columns().long2ObjectEntrySet().forEach(entry -> {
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
                if (top != ClientExplored.NO_TOP) {
                    span[0] = Math.min(span[0], top);
                    span[1] = Math.max(span[1], top);
                }
                for (int y = Math.max(0, py); y < Math.min(shot.height(), py + size); y++) {
                    for (int x = Math.max(0, px); x < Math.min(shot.width(), px + size); x++) {
                        int at = y * shot.width() + x;
                        if (value > open[at]) {
                            open[at] = value;
                            tops[at] = top;
                        }
                    }
                }
            }
        });
        int rock = shot.look().airColor();
        int gold = shot.look().finds().vaultMarkColor();
        int green = shot.look().finds().heardMarkColor();
        int blue = shot.look()
                .oreMarkColors()
                .getOrDefault(OreType.COBALTIUM, shot.look().rulerLabelColor());
        for (int i = 0; i < open.length; i++) {
            if (open[i] > 0) {
                // 1 is ground seen with nothing open under it. Where the player has been is drawn over any cave, and a
                // shaft brighter than a tunnel; a cave stays dim however deep it is.
                double share = Math.min(1, Math.sqrt((open[i] > VISITED ? open[i] - VISITED : open[i]) / BRIGHTEST));
                int alpha = open[i] == 1 ? 20 : (int) (open[i] > VISITED ? 170 + 85 * share : 40 + 70 * share);
                float deep = open[i] == 1 ? 1 : (float) (span[1] - tops[i]) / Math.max(1, span[1] - span[0]);
                int colour =
                        deep < 0.5f ? ARGB.srgbLerp(2 * deep, gold, green) : ARGB.srgbLerp(2 * deep - 1, green, blue);
                image.setPixel(
                        i % shot.width(),
                        i / shot.width(),
                        ScannerMap.over(ARGB.color(alpha, colour), rock)); // colour-ok: a theme colour, thinned
            }
        }
    }

    /** Open space, lighter than on the scanner: there everything round it is known, here most is not. */
    private static int space(ScannerLook look) {
        return ScannerMap.over(
                ARGB.color(SPACE_LIFT, look.rulerLabelColor()), look.airColor()); // colour-ok: a theme colour, thinned
    }

    /** Works out the piece ({@code across}, {@code down}), in 16s, of the cut. */
    private static Tile tile(MapPlane plane, int cut, boolean outlines, boolean oreFirst, int across, int down) {
        Tile tile = new Tile(new short[256], new short[256], new byte[256]);
        int[] rank = new int[256];
        int[] off = new int[256];
        int reach = outlines ? OUTLINE_REACH : HALF_CUT;
        for (int cube = (cut - reach) >> 4; cube <= (cut + reach) >> 4; cube++) {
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
                    int kind = rank(ClientExplored.reading(number), oreFirst);
                    if (from > HALF_CUT) {
                        if (kind != ROCK
                                && kind != ORE
                                && (tile.outlines()[i] == 0 || from < Math.abs(tile.outlines()[i]))) {
                            tile.outlines()[i] = (byte) (depth - cut);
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

    /** Which of the blocks in line is drawn. {@code oreFirst} false puts open space over ore. */
    private static int rank(Reading reading, boolean oreFirst) {
        return switch (reading.kind()) {
            case OPEN, VISITED -> oreFirst ? SPACE : ORE + 1;
            case ROCK, LAVA_NEAR -> ROCK;
            case ORE, LAVA, GAS, FIND_GLINT, CAVE_GLINT, FIND -> ORE;
        };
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

        Grid(Shot shot) {
            this.shot = shot;
            this.blocks = shot.scale().blocks();
            this.size = shot.scale().pixels();
            double scale = shot.scale().pixelsABlock();
            double leftEdge = shot.across() - shot.width() / 2.0 / scale;
            double topEdge = shot.down() - shot.height() / 2.0 / scale;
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
        }

        void draw(NativeImage image) {
            for (long key : pieces()) {
                splat(ChunkPos.getX(key), ChunkPos.getZ(key));
            }
            for (int i = 0; i < rank.length; i++) {
                if (rank[i] != NOTHING) {
                    stamp(image, i);
                }
            }
            outlines(image);
        }

        /** The pieces that some cube near enough the cut has something in, and that lie in the picture. */
        private LongOpenHashSet pieces() {
            LongOpenHashSet pieces = new LongOpenHashSet();
            int reach = shot.outlines() ? OUTLINE_REACH : HALF_CUT;
            int across0 = left >> 4;
            int across1 = (left + columns * blocks) >> 4;
            int down0 = top >> 4;
            int down1 = (top + rows * blocks) >> 4;
            int depth0 = (shot.cut() - reach) >> 4;
            int depth1 = (shot.cut() + reach) >> 4;
            for (long section : ClientExplored.sections()) {
                BlockPos corner = SectionPos.of(section).origin();
                int d = shot.plane().depth(corner) >> 4;
                int a = shot.plane().across(corner) >> 4;
                int v = shot.plane().down(corner) >> 4;
                if (d >= depth0 && d <= depth1 && a >= across0 && a <= across1 && v >= down0 && v <= down1) {
                    pieces.add(ChunkPos.pack(a, v));
                }
            }
            return pieces;
        }

        private void splat(int across, int down) {
            Tile tile = tiles.computeIfAbsent(
                    ChunkPos.pack(across, down),
                    any -> tile(shot.plane(), shot.cut(), shot.outlines(), shot.oreFirst(), across, down));
            for (int i = 0; i < 256; i++) {
                int column = Math.floorDiv((across << 4) + (i & 15) - left, blocks);
                int row = Math.floorDiv((down << 4) + (i >> 4) - top, blocks);
                if (column < 0 || column >= columns || row < 0 || row >= rows) {
                    continue;
                }
                int at = row * columns + column;
                byte off = tile.outlines()[i];
                if (off != 0 && (outline[at] == 0 || Math.abs(off) < Math.abs(outline[at]))) {
                    outline[at] = off;
                }
                short number = tile.readings()[i];
                if (number == 0) {
                    continue;
                }
                int kind = rank(ClientExplored.reading(number), true);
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
            return shot.plane().isUpright() ? -1 - (top + at / columns * blocks) : depth[at];
        }

        private void stamp(NativeImage image, int at) {
            int y = y(at);
            int number = reading[at];
            Reading of = ClientExplored.reading(number);
            int[] drawn;
            if (of.kind().isSpace()) {
                drawn = cells.computeIfAbsent(size, any -> {
                    int[] air = new int[size * size];
                    Arrays.fill(air, space(shot.look()));
                    return air;
                });
            } else {
                boolean plain = blocks > 1 && rank(of, true) == ORE;
                long key = (plain ? 1L << 62 : 0) | (long) number << 32 | (long) (y & 0xFFFF) << 8 | size;
                drawn = cells.computeIfAbsent(
                        key,
                        any -> plain
                                ? new int[] {shot.look().rockColor()}
                                : ScannerMap.drawn(shot.look(), ClientExplored.cell(of), of.state(), y, size));
            }
            int x0 = xOff + at % columns * size;
            int y0 = yOff + at / columns * size;
            for (int dy = Math.max(0, -y0); dy < size && y0 + dy < shot.height(); dy++) {
                for (int dx = Math.max(0, -x0); dx < size && x0 + dx < shot.width(); dx++) {
                    image.setPixel(x0 + dx, y0 + dy, drawn[dy * size + dx]);
                }
            }
        }

        /** Whether the outline of {@code at} shows: not under the cut's own open space or ore. */
        private boolean outlined(int at) {
            return outline[at] != 0 && rank[at] < SPACE;
        }

        /** Whether the space outlined at {@code at} goes on at its neighbour ({@code dx}, {@code dy}). */
        private boolean goesOn(int at, int dx, int dy) {
            int column = at % columns + dx;
            int row = at / columns + dy;
            if (column < 0 || column >= columns || row < 0 || row >= rows) {
                return true;
            }
            int other = row * columns + column;
            return outline[other] != 0 && Math.abs(outline[other] - outline[at]) <= OUTLINE_STEP;
        }

        private void outlines(NativeImage image) {
            int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            int line = Math.max(1, size / 8);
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
                    for (int[] side : sides) {
                        int next = beside(at, side[0], side[1]);
                        if (next >= 0
                                && !seen[next]
                                && outlined(next)
                                && Integer.signum(outline[next]) == Integer.signum(outline[at])) {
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
                for (int cell = 0; cell < tail; cell++) {
                    outline(image, queue[cell], sides, line);
                }
                found.add(label(queue, tail, shown));
            }
            // The largest first: the screen drops a label that would lie on one before it.
            found.sort(Comparator.comparingInt(Label::cells).reversed());
            labels = List.copyOf(found);
        }

        /** The cell ({@code dx}, {@code dy}) from {@code at}, or -1 past the grid. */
        private int beside(int at, int dx, int dy) {
            int column = at % columns + dx;
            int row = at / columns + dy;
            return column < 0 || column >= columns || row < 0 || row >= rows ? -1 : row * columns + column;
        }

        private boolean inPicture(int at) {
            int x = xOff + at % columns * size;
            int y = yOff + at / columns * size;
            return x >= 0 && x < shot.width() && y >= 0 && y < shot.height();
        }

        /**
         * One label for the space of the first {@code count} cells of {@code cells}: right of it, at the row in the
         * middle of what shows, past every cell that a line of text there would lie on, with the distance of the
         * part it stands beside.
         */
        private Label label(int[] cells, int count, int shown) {
            int top = shot.height();
            int bottom = 0;
            for (int i = 0; i < count; i++) {
                if (inPicture(cells[i])) {
                    int y = yOff + cells[i] / columns * size;
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
            int middle = (top + bottom) / 2;
            int right = 0;
            int beside = cells[0];
            for (int i = 0; i < count; i++) {
                int y = yOff + cells[i] / columns * size;
                int x = xOff + cells[i] % columns * size + size;
                if (inPicture(cells[i]) && Math.abs(y - middle) <= LABEL_HALF_HEIGHT && x > right) {
                    right = x;
                    beside = cells[i];
                }
            }
            return new Label(
                    right, middle, Math.abs(outline[beside]), shot.plane().isFront(outline[beside]), shown);
        }

        private void outline(NativeImage image, int at, int[][] sides, int line) {
            // On rock a faint line is lost in the texture, so there it is nearly solid whatever its distance.
            int far = 230 - 170 * (Math.abs(outline[at]) - HALF_CUT) / (OUTLINE_REACH - HALF_CUT);
            int alpha = rank[at] == ROCK ? Math.max(far, 210) : far;
            int colour = shot.look().rulerLabelColor();
            fill(image, at, 0, 0, size, size, ARGB.color(alpha / 6, colour)); // colour-ok: a theme colour, thinned
            for (int[] side : sides) {
                if (!goesOn(at, side[0], side[1])) {
                    fill(
                            image,
                            at,
                            side[0] > 0 ? size - line : 0,
                            side[1] > 0 ? size - line : 0,
                            side[0] == 0 ? size : line,
                            side[1] == 0 ? size : line,
                            ARGB.color(alpha, colour)); // colour-ok: a theme colour, thinned
                }
            }
        }

        private void fill(NativeImage image, int at, int x, int y, int width, int height, int argb) {
            int x0 = xOff + at % columns * size + x;
            int y0 = yOff + at / columns * size + y;
            for (int py = Math.max(0, y0); py < Math.min(shot.height(), y0 + height); py++) {
                for (int px = Math.max(0, x0); px < Math.min(shot.width(), x0 + width); px++) {
                    int under = image.getPixel(px, py);
                    image.setPixel(
                            px,
                            py,
                            ScannerMap.over(argb, under == 0 ? shot.look().frameColor() : under));
                }
            }
        }
    }
}
