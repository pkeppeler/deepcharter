package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Drawing helpers of the CRT look, shared by {@link CrtScreen} and the widgets. All colours come from {@link CrtTuning}. */
public final class CrtDraw {
    /** How far {@link #glowText}'s halo reaches past the text's own box, on every side. */
    public static final int GLOW_REACH = 1;

    private CrtDraw() {}

    /** Near-black background with a faint phosphor bloom along the top and bottom edges. */
    public static void backdrop(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom) {
        CrtTuning tuning = CrtTuning.current();
        graphics.fill(left, top, right, bottom, tuning.backgroundColor());
        int transparent = Colors.rgb(tuning.bloomColor());
        int bloom = Math.min(tuning.bloomHeight(), (bottom - top) / 2);
        graphics.fillGradient(left, top, right, top + bloom, tuning.bloomColor(), transparent);
        graphics.fillGradient(left, bottom - bloom, right, bottom, transparent, tuning.bloomColor());
    }

    /** One dark line every {@link CrtTuning#scanlineSpacing()} pixels, drawn over everything. */
    public static void scanlines(GuiGraphicsExtractor graphics, int width, int height) {
        roundedScanlines(graphics, 0, 0, width, height, 0);
    }

    /**
     * What is behind the content of a screen with the machine panel on: the wall, the phosphor backdrop in the glass rectangle, the frame
     * sprite over the whole screen and the decals. The frame's middle is see-through, so the glass shows in it.
     */
    public static void panelBackground(GuiGraphicsExtractor graphics, PanelLook panel, int width, int height) {
        graphics.fill(0, 0, width, height, panel.wallColor());
        PanelLook.Insets glass = panel.glass();
        backdrop(graphics, glass.left(), glass.top(), width - glass.right(), height - glass.bottom());
        sprite(graphics, PanelLook.FRAME, 0, 0, width, height);
        decal(graphics, PanelLook.NAMEPLATE, panel.nameplate(), width, height);
        decal(graphics, PanelLook.DRESS_A, panel.dressA(), width, height);
        decal(graphics, PanelLook.DRESS_B, panel.dressB(), width, height);
        decal(graphics, PanelLook.DRESS_C, panel.dressC(), width, height);
        decal(graphics, PanelLook.DRESS_D, panel.dressD(), width, height);
    }

    /** What goes over the content of a screen with the machine panel on: the glass sprite, then the scanlines, both inside the glass rectangle. */
    public static void panelGlass(GuiGraphicsExtractor graphics, PanelLook panel, int width, int height) {
        PanelLook.Insets glass = panel.glass();
        int right = width - glass.right();
        int bottom = height - glass.bottom();
        sprite(graphics, PanelLook.GLASS, glass.left(), glass.top(), right - glass.left(), bottom - glass.top());
        roundedScanlines(graphics, glass.left(), glass.top(), right, bottom, panel.glassRadius());
    }

    /** The scanlines in a rectangle with rounded corners: each line stops where the glass does ({@link PanelLook#scanlineInset}). */
    public static void roundedScanlines(
            GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, int radius) {
        CrtTuning tuning = CrtTuning.current();
        for (int y = top; y < bottom; y += tuning.scanlineSpacing()) {
            int inset = PanelLook.scanlineInset(radius, y - top, right - left, bottom - top);
            graphics.fill(left + inset, y, right - inset, y + 1, tuning.scanlineColor());
        }
    }

    /**
     * The face of a button of the machine panel: the under-fill, the button sprite for its state and, when {@code pips} is set (the whole
     * screen has room for pips, {@link #pipsFit}), the pip. Returns the x where the label starts.
     */
    public static int panelButtonFace(
            GuiGraphicsExtractor graphics,
            PanelLook panel,
            int x,
            int y,
            int width,
            int height,
            boolean active,
            boolean lit,
            int labelWidth,
            boolean pips) {
        graphics.fill(x, y, x + width, y + height, panel.buttonUnderColor());
        sprite(
                graphics,
                !active ? PanelLook.BUTTON_OFF : lit ? PanelLook.BUTTON_HOT : PanelLook.BUTTON,
                x,
                y,
                width,
                height);
        if (pips && panel.pipSize() > 0 && panel.buttonAlign() == 1) {
            sprite(
                    graphics,
                    !active ? PanelLook.PIP_OFF : lit ? PanelLook.PIP_HOT : PanelLook.PIP,
                    x + panel.pipX(),
                    y + (height - panel.pipSize()) / 2 + panel.pipY(),
                    panel.pipSize(),
                    panel.pipSize());
        }
        return x + panel.labelStart(width, labelWidth, pips);
    }

    /**
     * Whether every button of {@code screen} has room for its pip beside its label in the terminal font. A screen draws pips on all of its
     * buttons or on none: a pip on most of them and not on one reads as a fault.
     */
    public static boolean pipsFit(PanelLook panel, Font font, Screen screen) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof PanelButton button
                    && child instanceof AbstractWidget widget
                    && widget.visible
                    && !panel.showsPip(widget.getWidth(), button.panelLabelWidth(font))) {
                return false;
            }
        }
        return true;
    }

    private static void decal(
            GuiGraphicsExtractor graphics, Identifier sprite, PanelLook.Decal decal, int width, int height) {
        if (decal.on()) {
            sprite(graphics, sprite, decal.left(width), decal.top(height), decal.width(), decal.height());
        }
    }

    /** A GUI sprite stretched, or cut in nine if its metadata says so, over a rectangle. */
    public static void sprite(GuiGraphicsExtractor graphics, Identifier sprite, int x, int y, int width, int height) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height);
    }

    /** Text with a halo: a dim copy {@link #GLOW_REACH} out in each direction, then the bright text on top. */
    public static void glowText(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
        glowText(graphics, font, CrtText.of(text), x, y, color);
    }

    /** {@link #glowText(GuiGraphicsExtractor, Font, String, int, int, int)} for text already styled, such as {@link CrtText#terminal}. */
    public static void glowText(GuiGraphicsExtractor graphics, Font font, Component styled, int x, int y, int color) {
        int halo = CrtTuning.current().glowColor();
        graphics.text(font, styled, x - GLOW_REACH, y, halo, false);
        graphics.text(font, styled, x + GLOW_REACH, y, halo, false);
        graphics.text(font, styled, x, y - GLOW_REACH, halo, false);
        graphics.text(font, styled, x, y + GLOW_REACH, halo, false);
        graphics.text(font, styled, x, y, color, false);
    }

    /** The room between a {@link #swatch} and the text beside it. */
    public static final int SWATCH_GAP = 3;

    /** A swatch waiting to be drawn over the scanlines. */
    private record Swatch(int x, int y, int size, int fill, int border) {}

    /** Swatches of the frame being drawn, which {@link #drawSwatches} puts over the scanlines. Render thread only. */
    private static final List<Swatch> SWATCHES = new ArrayList<>();

    /** A swatch's side for {@code font}: the text line's height, so it stands taller than a capital beside it. */
    public static int swatchSize(Font font) {
        return font.lineHeight;
    }

    /**
     * A square of {@code fill} in a thin {@code border} beside text whose line starts at {@code labelY}: a pod's paint by
     * its serial or on its button (#1601). It is drawn by {@link #drawSwatches} once the screen's scanlines are down, so
     * the phosphor tint never shifts the colour it shows.
     */
    public static void swatch(Font font, int fill, int border, int x, int labelY) {
        SWATCHES.add(new Swatch(x, labelY - 1, swatchSize(font), fill, border));
    }

    /** Draws the swatches queued this frame and clears them. {@link CrtScreen} calls it last. */
    static void drawSwatches(GuiGraphicsExtractor graphics) {
        for (Swatch swatch : SWATCHES) {
            int right = swatch.x() + swatch.size();
            int bottom = swatch.y() + swatch.size();
            graphics.fill(swatch.x(), swatch.y(), right, bottom, swatch.fill());
            border(graphics, swatch.x(), swatch.y(), right, bottom, swatch.border());
        }
        SWATCHES.clear();
    }

    /** A one-pixel rectangle outline. */
    public static void border(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, int color) {
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        graphics.fill(left, top, left + 1, bottom, color);
        graphics.fill(right - 1, top, right, bottom, color);
    }

    /**
     * A screen's title in capitals in bright phosphor at {@code margin} (from the left and from {@code top}), and the dim rule under it,
     * which runs from {@code margin} to {@code right}.
     */
    public static void header(GuiGraphicsExtractor graphics, Font font, String title, int left, int top, int right) {
        header(graphics, font, CrtText.of(title), left, top, right);
    }

    /** {@link #header(GuiGraphicsExtractor, Font, String, int, int, int)} for a title already styled, such as {@link CrtText#terminal}. */
    public static void header(GuiGraphicsExtractor graphics, Font font, Component title, int left, int top, int right) {
        CrtTuning tuning = CrtTuning.current();
        glowText(graphics, font, title, left, top, tuning.phosphorColor());
        int ruleTop = top + font.lineHeight + tuning.headerRuleGap();
        border(
                graphics,
                left - tuning.headerRuleInset(),
                ruleTop,
                right + tuning.headerRuleInset(),
                ruleTop + 1,
                tuning.dimColor());
    }

    /** {@code text} in the pixel digits (#1539) with its top left at ({@code x}, {@code y}), tinted {@code color}: a GUI pixel to a texel, never scaled. */
    public static void pixelDigits(
            GuiGraphicsExtractor graphics, String text, int x, int y, int color, CockpitLook.Digits look) {
        for (PixelDigits.Cell cell : PixelDigits.layout(text, look)) {
            graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    PixelDigits.SHEET,
                    x + cell.x(),
                    y,
                    (float) cell.u(),
                    0f,
                    cell.width(),
                    look.height(),
                    cell.width(),
                    look.height(),
                    PixelDigits.sheetWidth(look),
                    look.height(),
                    color);
        }
    }

    /**
     * A list's scroll bar ({@link ScrollList#placeBar}): the outline in the dim colour, the thumb filled in phosphor,
     * and an arrow in each end cell, in phosphor while rows are hidden past that end and dim once it is reached.
     */
    static void scrollBar(GuiGraphicsExtractor graphics, ScrollList.Bar bar, boolean moreAbove, boolean moreBelow) {
        CrtTuning tuning = CrtTuning.current();
        int dim = PanelLook.dimText(tuning.dimColor());
        graphics.fill(bar.left(), bar.top(), bar.right(), bar.bottom(), tuning.backgroundColor());
        border(graphics, bar.left(), bar.top(), bar.right(), bar.bottom(), dim);
        graphics.fill(bar.left(), bar.trackTop() - 1, bar.right(), bar.trackTop(), dim);
        graphics.fill(bar.left(), bar.trackBottom(), bar.right(), bar.trackBottom() + 1, dim);
        graphics.fill(bar.left() + 1, bar.thumbTop(), bar.right() - 1, bar.thumbBottom(), tuning.phosphorColor());
        arrow(
                graphics,
                bar.left(),
                bar.top(),
                bar.right() - bar.left(),
                true,
                moreAbove ? tuning.phosphorColor() : dim);
        arrow(
                graphics,
                bar.left(),
                bar.trackBottom(),
                bar.right() - bar.left(),
                false,
                moreBelow ? tuning.phosphorColor() : dim);
    }

    /**
     * A triangle pointing up or down, centred in the {@code size} square cell at {@code x}, {@code y}, inside its
     * outline.
     */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, int size, boolean up, int color) {
        int rows = Math.max(1, (size - 1) / 2);
        int top = y + (size - rows) / 2;
        for (int row = 0; row < rows; row++) {
            int half = up ? row : rows - 1 - row;
            int centre = x + size / 2;
            graphics.fill(centre - half, top + row, centre + half + 1, top + row + 1, color);
        }
    }
}
