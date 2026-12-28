package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.layer.LatticeLook;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The scanner's cells as one picture: every known cell of a slice is the block's texture scaled down to the cell's size on screen,
 * with the theme's shade, lift or tint over it, and the picture is one texture drawn with one blit. Drawing each cell as its own blit of
 * the block atlas was measured at 282 ms a frame against 0.30 ms with no scanner (#537, 7,857 cells at the largest tier, where main's fill() per cell
 * costs the same); one blit costs the same at any scan size, and the picture is rebuilt only when the scanner rescans, every few ticks, or
 * when the resources reload.
 *
 * <p>A cell drawn in fewer screen pixels than {@link ScannerLook#oreMarkBelowPixels()} cannot show a texture. There an
 * ore cell is one flat mark of its ore's colour (see {@link #oreMark}), which stays easy to spot, and rock takes the
 * darker small-cell shade; every other cell keeps its texture. Two quadrants of a textured rock cell are lightened and
 * two darkened by a pattern its block's place picks ({@link ScannerGrain}), so uniform rock is not one repeated tile.
 *
 * <p>A cell's pixels are read from the active resource pack's texture file for the sprite that {@link ScannerSprites} names, because the block
 * atlas lives on the graphics card and cannot be read back. The first frame of an animated texture is the cell's. Each texture is
 * scaled to the cell by a small supersample (see {@link #scale(int[], int, int, int)}), so the grain stays where it is and keeps its contrast. The scaled tiles are kept until the resources reload.
 */
final class ScannerMap {
    private static final Logger LOGGER = LoggerFactory.getLogger("ScannerMap");
    private static final TagKey<Block> GOLD_ORES =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("c", "ores/gold"));

    /** The alpha byte of an opaque ARGB colour: a mask, not a colour. */
    private static final int OPAQUE = 255 << 24;

    private static final int SUPERSAMPLE = 2;

    /**
     * The cockpit's and plain panel's picture, and the full view's (#1507): each keeps its own size, so neither
     * rebuilds the other's.
     */
    static final ScannerMap HUD = new ScannerMap("scanner_map");

    static final ScannerMap VIEW = new ScannerMap("scanner_view_map");

    private final Identifier id;
    /** The picture; null before the first scan is drawn and after {@link #release}. */
    private @Nullable DynamicTexture texture;

    /** Whether the last release of a picture ran on the render thread; null until one has. */
    private volatile @Nullable Boolean releasedOnRenderThread;

    private int textureWidth;
    private int textureHeight;
    /** What the texture shows, so that a frame with the same slice at the same size and look draws without a rebuild. */
    private @Nullable ScanSlice builtFrom;

    private int builtPixels;
    private @Nullable ScannerLook builtLook;
    /** The model set the picture was read from: a resource reload bakes a new one, and a held slice must then be drawn again from the new pack. */
    private @Nullable BlockStateModelSet builtModels;

    /** Scaled tiles by sprite and size, for the model set they were read from; a resource reload bakes a new set, which drops them. A sprite with no readable file is an empty entry. */
    private static final Map<TileKey, Optional<int[]>> TILES = new HashMap<>();

    /** The model set {@code TILES} was read from; null when no tile has been read. */
    private static @Nullable BlockStateModelSet tilesFrom;

    /**
     * {@code tint} is the colour the first layer is multiplied by ({@link RockTint}), {@link RockTint#NEUTRAL} for
     * none.
     */
    private record TileKey(List<Identifier> sprites, int pixels, int backdrop, int tint) {}

    private ScannerMap(String path) {
        this.id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    boolean held() {
        return texture != null;
    }

    @Nullable
    Boolean releasedOnRenderThread() {
        return releasedOnRenderThread;
    }

    /** Draws the known cells of {@code slice}, {@code cell} GUI pixels each, the top left of the area at ({@code left}, {@code top}). Air is left as it is. */
    void draw(GuiGraphicsExtractor graphics, ScanSlice slice, ScannerLook look, int cell, int left, int top) {
        ScanArea area = slice.area();
        int guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        // Past full size (#1948) the picture stays at full size and the blit scales it up by a whole factor, nearest
        // neighbour: a texture has no more pixels to show, and a picture built at 4 times full size would be 16 times
        // as large.
        int pixels = Math.min(cell, ScannerViewScreen.fullZoom(guiScale)) * guiScale;
        BlockStateModelSet models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        // A rescan of unchanged rock reads the same: the picture is not rebuilt for it (#1507).
        ScanSlice shown = builtFrom;
        boolean same = shown != null && shown.sameReading(slice);
        if (!same || pixels != builtPixels || !look.equals(builtLook) || models != builtModels) {
            build(slice, look, pixels, models);
            builtFrom = slice;
            builtPixels = pixels;
            builtLook = look;
            builtModels = models;
        }
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                id,
                left,
                top,
                0f,
                0f,
                area.columns() * cell,
                area.rows() * cell,
                textureWidth,
                textureHeight,
                textureWidth,
                textureHeight);
    }

    /**
     * Drops the picture and what it was drawn from: when the player has left the world, as the texture can be large and
     * nothing draws it until the next scan, and the full view's when the view closes (#1507). The tiles both pictures
     * share stay; {@link #releaseTiles} drops them. Render thread only.
     */
    void release() {
        if (texture != null) {
            releasedOnRenderThread = RenderSystem.isOnRenderThread();
            Minecraft.getInstance().getTextureManager().release(id);
            texture = null;
        }
        textureWidth = 0;
        textureHeight = 0;
        builtFrom = null;
        builtLook = null;
        builtModels = null;
    }

    /** Drops the scaled tiles both pictures read, when the player has left the world. */
    static void releaseTiles() {
        TILES.clear();
        tilesFrom = null;
    }

    private void build(ScanSlice slice, ScannerLook look, int pixels, BlockStateModelSet models) {
        ScanArea area = slice.area();
        int width = area.columns() * pixels;
        int height = area.rows() * pixels;
        Minecraft client = Minecraft.getInstance();
        readTilesFrom(models);
        if (texture == null || width != textureWidth || height != textureHeight) {
            if (texture != null) {
                client.getTextureManager().release(id);
            }
            texture = new DynamicTexture(() -> "deepcharter " + id.getPath(), width, height, true);
            client.getTextureManager().register(id, texture);
            textureWidth = width;
            textureHeight = height;
        }
        NativeImage image = texture.getPixels();
        boolean small = pixels < look.oreMarkBelowPixels();
        for (int up = area.up(); up >= -area.down(); up--) {
            for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                Cell found = slice.cell(ahead, up);
                int x = (ahead + area.halfWidth()) * pixels;
                int y = (area.up() - up) * pixels;
                Optional<Integer> mark = small ? smallMark(look, found) : Optional.empty();
                if (found instanceof Cell.Air) {
                    fillTile(image, x, y, pixels, 0);
                } else if (mark.isPresent()) {
                    fillTile(image, x, y, pixels, mark.get());
                } else {
                    // The scanner draws a rock as the world does: the neutral texture times the colour of its depth.
                    int tint = ScannerTint.quantise(
                            RockTint.of(slice.state(ahead, up), slice.origin().getY() + up));
                    Optional<int[]> tile =
                            tile(ScannerSprites.of(slice, found, ahead, up), pixels, look.airColor(), tint);
                    if (tile.isEmpty()) {
                        fillTile(image, x, y, pixels, flatColour(look, found));
                    } else {
                        copyTile(
                                image,
                                x,
                                y,
                                pixels,
                                tile.get(),
                                overlay(look, found, small),
                                pixels >= look.oreOutlineMinPixels() ? outline(look, found) : 0,
                                found instanceof Cell.Rock ? ScannerGrain.pattern(slice.posLong(ahead, up)) : 0,
                                look.rockGrainLevels());
                    }
                }
            }
        }
        texture.upload();
    }

    /**
     * A cell of the explored map (#2264) as this map draws one, {@code pixels} square, but for its rock grain: the
     * block's texture at the tint of the height {@code y} and with the look {@code zone} of layer 5, or a flat mark
     * where a cell is too small for a texture.
     */
    static int[] drawn(ScannerLook look, Cell found, BlockState state, LatticeLook zone, int y, int pixels) {
        readTilesFrom(Minecraft.getInstance().getModelManager().getBlockStateModelSet());
        boolean small = pixels < look.oreMarkBelowPixels();
        int[] cell = new int[pixels * pixels];
        Optional<Integer> flat = small ? smallMark(look, found) : Optional.empty();
        Optional<int[]> tile = flat.isPresent()
                ? Optional.empty()
                : tile(
                        ScannerSprites.of(found, state, zone),
                        pixels,
                        look.airColor(),
                        ScannerTint.quantise(RockTint.of(state, y)));
        int colour = OPAQUE | flat.orElseGet(() -> flatColour(look, found));
        int outline = pixels >= look.oreOutlineMinPixels() ? outline(look, found) : 0;
        for (int i = 0; i < cell.length; i++) {
            int argb = tile.isPresent() ? over(overlay(look, found, small), tile.get()[i]) : colour;
            int x = i % pixels;
            boolean edge = x == 0 || x == pixels - 1 || i < pixels || i >= cell.length - pixels;
            cell[i] = edge ? over(outline, argb) : argb;
        }
        return cell;
    }

    /** Drops the scaled tiles of another model set than {@code models}. */
    private static void readTilesFrom(BlockStateModelSet models) {
        if (models != tilesFrom) {
            TILES.clear();
            tilesFrom = models;
        }
    }

    /** The flat mark of a cell too small for a texture; empty for one that keeps its texture there. */
    private static Optional<Integer> smallMark(ScannerLook look, Cell cell) {
        return switch (cell) {
            case Cell.Ore ore -> Optional.of(oreMark(look, ore));
            case Cell.FindGlint glint -> Optional.of(glintColor(look, glint));
            case Cell.Find find -> Optional.of(findMark(look, find));
            case Cell.Air _, Cell.Rock _, Cell.Lava _, Cell.LavaNear _, Cell.Gas _ -> Optional.empty();
        };
    }

    private static void fillTile(NativeImage image, int x, int y, int pixels, int argb) {
        for (int dy = 0; dy < pixels; dy++) {
            for (int dx = 0; dx < pixels; dx++) {
                image.setPixel(x + dx, y + dy, argb);
            }
        }
    }

    /**
     * The tile with {@code overlay} laid over it, a one-pixel frame of {@code outline} round its edge ({@code 0}:
     * none), and the grain {@code pattern} at up to {@code levels} ({@link ScannerGrain}).
     */
    private static void copyTile(
            NativeImage image,
            int x,
            int y,
            int pixels,
            int[] tile,
            int overlay,
            int outline,
            int pattern,
            int levels) {
        int[] shaded = new int[tile.length];
        for (int i = 0; i < tile.length; i++) {
            shaded[i] = over(overlay, tile[i]);
        }
        int amplitude = pattern == 0 ? 0 : ScannerGrain.amplitude(levels, shaded);
        for (int dy = 0; dy < pixels; dy++) {
            for (int dx = 0; dx < pixels; dx++) {
                int argb = shift(shaded[dy * pixels + dx], ScannerGrain.levels(pattern, amplitude, dx, dy, pixels));
                boolean edge = dx == 0 || dy == 0 || dx == pixels - 1 || dy == pixels - 1;
                image.setPixel(x + dx, y + dy, edge ? over(outline, argb) : argb);
            }
        }
    }

    /**
     * {@code argb} with each colour channel moved by {@code levels}, which {@link ScannerGrain#amplitude} keeps in 0 to
     * 255.
     */
    private static int shift(int argb, int levels) {
        if (levels == 0) {
            return argb;
        }
        int result = argb & OPAQUE;
        for (int bits = 0; bits <= 16; bits += 8) {
            result |= (((argb >> bits) & 0xFF) + levels) << bits;
        }
        return result;
    }

    /** The colour laid over a cell's texture, {@code small} when cells are too small to read a texture ({@link ScannerLook#oreMarkBelowPixels()}); transparent for a cell that has none. */
    private static int overlay(ScannerLook look, Cell cell, boolean small) {
        return switch (cell) {
            case Cell.Air air -> 0;
            case Cell.Rock rock -> small ? look.smallRockShadeColor() : look.rockShadeColor();
            case Cell.Lava lava -> look.lavaTintColor();
            case Cell.LavaNear near -> look.lavaNearShadeColor();
            case Cell.Gas gas -> look.gasTintColor();
            case Cell.Ore ore -> isGold(ore) ? look.goldOreLiftColor() : look.oreLiftColor();
            case Cell.FindGlint glint ->
                glint.cave() ? look.finds().caveGlintTintColor() : look.finds().glintTintColor();
            case Cell.Find find -> look.oreLiftColor();
        };
    }

    /** The colour of the one-pixel frame round a cell; transparent for a cell that has none. */
    private static int outline(ScannerLook look, Cell cell) {
        return switch (cell) {
            case Cell.Ore ore -> isGold(ore) ? look.goldOreOutlineColor() : look.oreOutlineColor();
            case Cell.FindGlint glint -> glintColor(look, glint);
            case Cell.Find _ -> look.finds().glintColor();
            case Cell.Air _, Cell.Rock _, Cell.Lava _, Cell.LavaNear _, Cell.Gas _ -> 0;
        };
    }

    /** A glint's frame and small-cell mark: a crate cave's (#1653) its own, so it does not read as a find's. */
    private static int glintColor(ScannerLook look, Cell.FindGlint glint) {
        return glint.cave() ? look.finds().crateMarkColor() : look.finds().glintColor();
    }

    /** The flat mark of a named find in a small cell: its kind's colour (#1659). */
    private static int findMark(ScannerLook look, Cell.Find find) {
        // A deep crate (#1653) has no kind: its mark is the crate cave's.
        return FindRegistry.kindOf(find.block())
                .map(kind -> Objects.requireNonNull(
                        look.finds().kindMarkColors().get(kind),
                        () -> "ScannerLook.Finds.of gives every FindKind a mark colour, so " + kind
                                + " has none only in a hand-built look"))
                .orElse(look.finds().crateMarkColor());
    }

    /** The flat mark an ore cell is drawn as when cells are too small to read a texture: the mod's ore in its own colour, any other ore in the generic ore colours. */
    private static int oreMark(ScannerLook look, Cell.Ore ore) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(ore.block());
        for (OreType type : OreType.values()) {
            if (type.blockId().equals(id)) {
                return Objects.requireNonNull(
                        look.oreMarkColors().get(type),
                        () -> "ScannerLook.of gives every OreType a mark colour, so " + type
                                + " has none only in a hand-built look");
            }
        }
        return flatColour(look, ore);
    }

    /** The flat mark of a cell that is neither rock nor space, for a view that shows no textures (#2292). */
    static int markColour(ScannerLook look, Cell cell) {
        return switch (cell) {
            case Cell.Ore ore -> oreMark(look, ore);
            case Cell.Find find -> findMark(look, find);
            case Cell.Air _, Cell.Rock _, Cell.Lava _, Cell.LavaNear _, Cell.Gas _, Cell.FindGlint _ ->
                flatColour(look, cell);
        };
    }

    /** Opaque ARGB for a cell with no usable sprite; ore gets its own colour per ore, falling back to a generic one. */
    private static int flatColour(ScannerLook look, Cell cell) {
        return switch (cell) {
            case Cell.Air air -> look.airColor();
            case Cell.Rock rock -> look.rockColor();
            case Cell.Lava lava -> look.lavaColor();
            case Cell.LavaNear near -> look.lavaNearColor();
            case Cell.Gas gas -> look.gasColor();
            case Cell.Ore ore -> isGold(ore) ? look.goldOreColor() : look.oreColor();
            case Cell.FindGlint glint -> glintColor(look, glint);
            case Cell.Find find -> look.finds().glintColor();
        };
    }

    private static boolean isGold(Cell.Ore ore) {
        return ore.block().defaultBlockState().is(GOLD_ORES);
    }

    /** {@code top} (ARGB, any alpha) laid over the opaque {@code bottom}: an opaque ARGB. */
    static int over(int top, int bottom) {
        int alpha = top >>> 24;
        if (alpha == 0) {
            return bottom;
        }
        int result = OPAQUE;
        for (int shift = 0; shift <= 16; shift += 8) {
            int blended = (((top >> shift) & 0xFF) * alpha + ((bottom >> shift) & 0xFF) * (255 - alpha) + 127) / 255;
            result |= blended << shift;
        }
        return result;
    }

    /** The layers laid over each other, bottom first, over {@code backdrop}, each scaled to {@code pixels} square; empty when there are none or one cannot be read. */
    private static Optional<int[]> tile(List<TextureAtlasSprite> layers, int pixels, int backdrop, int tint) {
        if (layers.isEmpty()) {
            return Optional.empty();
        }
        return TILES.computeIfAbsent(
                new TileKey(
                        layers.stream().map(sprite -> sprite.contents().name()).toList(), pixels, backdrop, tint),
                key -> compose(layers, pixels, backdrop, tint));
    }

    /**
     * The layers over {@code backdrop}; the first (the rock, under an ore's flecks) is multiplied by {@code tint}
     * first.
     */
    private static Optional<int[]> compose(List<TextureAtlasSprite> layers, int pixels, int backdrop, int tint) {
        int[] tile = new int[pixels * pixels];
        Arrays.fill(tile, OPAQUE | backdrop);
        for (int index = 0; index < layers.size(); index++) {
            Optional<int[]> scaled = read(layers.get(index), pixels);
            if (scaled.isEmpty()) {
                return Optional.empty();
            }
            for (int i = 0; i < tile.length; i++) {
                int pixel = index == 0 ? ScannerTint.multiply(scaled.get()[i], tint) : scaled.get()[i];
                tile[i] = over(pixel, tile[i]);
            }
        }
        return Optional.of(tile);
    }

    /** The first frame of the sprite's texture file in the active packs, scaled to {@code pixels} square, with alpha; empty when the file cannot be read. */
    private static Optional<int[]> read(TextureAtlasSprite sprite, int pixels) {
        Identifier name = sprite.contents().name();
        Identifier file = name.withPrefix("textures/").withSuffix(".png");
        try (InputStream stream = Minecraft.getInstance()
                        .getResourceManager()
                        .getResourceOrThrow(file)
                        .open();
                NativeImage source = NativeImage.read(stream)) {
            return Optional.of(
                    scale(source, sprite.contents().width(), sprite.contents().height(), pixels));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("The scanner cannot read {} to draw it: {}", file, e.toString());
            return Optional.empty();
        }
    }

    /**
     * The top left {@code frameWidth} by {@code frameHeight} pixels of {@code source} scaled to {@code size} square by supersample. ARGB: each result pixel's
     * alpha is how much of the frame under it is not see-through.
     */
    static int[] scale(NativeImage source, int frameWidth, int frameHeight, int size) {
        int[] argb = new int[frameWidth * frameHeight];
        for (int y = 0; y < frameHeight; y++) {
            for (int x = 0; x < frameWidth; x++) {
                argb[y * frameWidth + x] = source.getPixel(x, y);
            }
        }
        return scale(argb, frameWidth, frameHeight, size);
    }

    /**
     * As {@link #scale(NativeImage, int, int, int)}, for the pixels of the frame, row by row. Each result pixel is the mean of a
     * {@value #SUPERSAMPLE} by {@value #SUPERSAMPLE} grid of points over the part of the frame it covers: smoother than one point, where a
     * speck of the grain is kept or lost by luck, and crisper than the mean of the whole part, which flattens a fine grain to grey.
     */
    static int[] scale(int[] argb, int frameWidth, int frameHeight, int size) {
        int[] scaled = new int[size * size];
        for (int oy = 0; oy < size; oy++) {
            for (int ox = 0; ox < size; ox++) {
                double red = 0;
                double green = 0;
                double blue = 0;
                double alpha = 0;
                for (int gy = 0; gy < SUPERSAMPLE; gy++) {
                    int sy = Math.min(frameHeight - 1, (int) ((oy + (gy + 0.5) / SUPERSAMPLE) * frameHeight / size));
                    for (int gx = 0; gx < SUPERSAMPLE; gx++) {
                        int sx = Math.min(frameWidth - 1, (int) ((ox + (gx + 0.5) / SUPERSAMPLE) * frameWidth / size));
                        int pixel = argb[sy * frameWidth + sx];
                        double a = (pixel >>> 24) / 255.0;
                        // Colour counts by its alpha, so a see-through pixel does not drag the cell towards black.
                        red += a * ((pixel >> 16) & 0xFF);
                        green += a * ((pixel >> 8) & 0xFF);
                        blue += a * (pixel & 0xFF);
                        alpha += a;
                    }
                }
                int colour = alpha == 0
                        ? 0
                        : ((int) Math.round(red / alpha) << 16)
                                | ((int) Math.round(green / alpha) << 8)
                                | (int) Math.round(blue / alpha);
                int coverage = (int) Math.round(255 * alpha / (SUPERSAMPLE * SUPERSAMPLE));
                scaled[oy * size + ox] = coverage << 24 | colour;
            }
        }
        return scaled;
    }
}
