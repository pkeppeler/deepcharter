package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A flat phosphor-outlined button, or with the machine panel on ({@link PanelLook}) a button drawn from the pack's button sprites. It
 * extends the vanilla {@link Button}, so focus, keys, narration and GameTest's {@code clickScreenButton} work as for any button.
 */
public final class CrtButton extends Button implements PanelButton {
    private boolean marked;
    private boolean selected;
    private boolean link;
    private Optional<Component> about = Optional.empty();
    private Optional<Component> narration = Optional.empty();
    private OptionalInt swatch = OptionalInt.empty();
    private int swatchBorder;

    public CrtButton(int x, int y, int width, int height, Component label, OnPress onPress) {
        super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
    }

    /**
     * Draws this button lit, as it is when the cursor is on it, for as long as it is marked: a list shows its chosen row that way, so the label
     * needs no marker in front of it and keeps its room.
     */
    public CrtButton marked(boolean marked) {
        this.marked = marked;
        return this;
    }

    /**
     * Draws this button as the selected one of a row of tabs: lit on the machine panel, and on the plain CRT inverted,
     * a phosphor face with dark letters, so it reads apart from a lit row or the button under the cursor (#1617).
     */
    public CrtButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    /**
     * Draws a square of {@code fill} in a thin {@code border} (opaque ARGB, theme data) before the label, laid out with
     * it on the plain CRT and on the machine panel alike: a paint's swatch on its button (#1601).
     */
    public CrtButton swatch(int fill, int border) {
        this.swatch = OptionalInt.of(fill);
        this.swatchBorder = border;
        return this;
    }

    /**
     * Draws this button as a line of text with no box, from its left edge, in the phosphor colour: underlined while it
     * can be pressed, with a hover fill behind it while pointed at. A list of names that each open something (the parts
     * a Mole or a terminal takes, #1944) reads as text and still takes clicks, keys and tips.
     */
    public CrtButton link() {
        this.link = true;
        return this;
    }

    /**
     * The most a label can be wide in a button {@code width} wide: with the machine panel drawn, inside the left-set
     * label's padding and the sprite's right border, else inside the plain button's own border. A pip is dropped where
     * it does not fit, so it takes none of this room.
     */
    public static int labelRoom(int width) {
        if (PanelLook.drawn()) {
            PanelLook panel = PanelLook.current();
            // A centred label keeps the sprite's border clear on both sides.
            int left = panel.buttonAlign() == 0 ? PanelLook.LABEL_MARGIN : panel.buttonPad();
            return width - left - PanelLook.LABEL_MARGIN;
        }
        return width - 2;
    }

    @Override
    public boolean drawsFace() {
        return !link;
    }

    /** Sets what a screen reader says for the button in place of its label, which may be terse marks. */
    public CrtButton narration(Component narration) {
        this.narration = Optional.of(narration);
        return this;
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return narration.map(AbstractWidget::wrapDefaultNarrationMessage).orElseGet(super::createNarrationMessage);
    }

    /** Sets what the row does, which {@link AboutTip} shows while the player points at the button, before the press. */
    public CrtButton about(Component about) {
        this.about = Optional.of(about);
        return this;
    }

    /** What the row does, when it says. */
    public Optional<Component> about() {
        return about;
    }

    @Override
    public int panelLabelWidth(Font font) {
        return swatchWidth(font) + CrtText.width(font, getMessage().getString());
    }

    /** The room the swatch and its gap take before the label: none without one. */
    private int swatchWidth(Font font) {
        return swatch.isPresent() ? CrtDraw.swatchSize(font) + CrtDraw.SWATCH_GAP : 0;
    }

    /** Draws the swatch, if any, with its left at {@code x}, centred on the label line at {@code labelY}. */
    private void drawSwatch(Font font, int x, int labelY) {
        if (swatch.isPresent()) {
            CrtDraw.swatch(font, swatch.getAsInt(), swatchBorder, x, labelY);
        }
    }

    /** The base class paints the vanilla sprite first; the fill here is opaque and covers it. */
    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        boolean lit = (isHoveredOrFocused() || marked || selected) && active;
        Font font = Minecraft.getInstance().font;
        if (!drawsFace()) {
            boolean pointed = isHoveredOrFocused() && active;
            if (pointed) {
                graphics.fill(getX(), getY(), getRight(), getBottom(), tuning.hoverFillColor());
            }
            String text = getMessage().getString();
            int y = getY() + (getHeight() - font.lineHeight) / 2;
            CrtDraw.glowText(graphics, font, text, getX(), y, tuning.phosphorColor());
            if (active) {
                // The underline says it can be pressed, as a link does.
                int underline = y + font.lineHeight;
                graphics.fill(
                        getX(), underline, getX() + CrtText.width(font, text), underline + 1, tuning.phosphorColor());
            }
            return;
        }
        PanelLook panel = PanelLook.current();
        Screen drawn = PanelLook.drawnScreen();
        if (drawn != null) {
            String text = getMessage().getString();
            int x = CrtDraw.panelButtonFace(
                    graphics,
                    panel,
                    getX(),
                    getY(),
                    getWidth(),
                    getHeight(),
                    active,
                    lit,
                    panelLabelWidth(font),
                    CrtDraw.pipsFit(panel, font, drawn));
            int y = getY() + (getHeight() - font.lineHeight) / 2 + tuning.buttonLabelOffset();
            int ink = panel.labelColor(active, lit);
            drawSwatch(font, x, y);
            graphics.text(font, CrtText.of(text), x + swatchWidth(font), y, ink, false);
            return;
        }
        if (selected) {
            graphics.fill(getX(), getY(), getRight(), getBottom(), tuning.phosphorColor());
            String label = getMessage().getString();
            int left = getX() + (getWidth() - font.width(label) - swatchWidth(font)) / 2;
            int top = getY() + (getHeight() - font.lineHeight) / 2 + tuning.buttonLabelOffset();
            drawSwatch(font, left, top);
            graphics.text(
                    font, Component.literal(label), left + swatchWidth(font), top, tuning.backgroundColor(), false);
            return;
        }
        graphics.fill(
                getX(), getY(), getRight(), getBottom(), lit ? tuning.hoverFillColor() : tuning.backgroundColor());
        CrtDraw.border(
                graphics, getX(), getY(), getRight(), getBottom(), lit ? tuning.phosphorColor() : tuning.dimColor());
        // As it is styled: a map that writes in the terminal font off the panel has its button in it too.
        Component label = getMessage();
        int x = getX() + (getWidth() - font.width(label) - swatchWidth(font)) / 2;
        int y = getY() + (getHeight() - font.lineHeight) / 2 + tuning.buttonLabelOffset();
        drawSwatch(font, x, y);
        CrtDraw.glowText(
                graphics, font, label, x + swatchWidth(font), y, active ? tuning.phosphorColor() : tuning.dimColor());
    }
}
