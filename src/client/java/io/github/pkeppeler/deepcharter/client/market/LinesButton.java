package io.github.pkeppeler.deepcharter.client.market;

import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.PanelButton;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * A phosphor-outlined button, as {@link io.github.pkeppeler.deepcharter.client.ui.CrtButton}, of two or three lines of
 * text: the first in the label's colour, the rest softened, except a sale's split, which is the label's colour too. Its
 * message is what the narrator and GameTest's {@code clickScreenButton} read, which may say less than the lines.
 */
public class LinesButton extends Button implements PanelButton {
    /** Two lines fit in a button of the standard height. */
    static final int HEIGHT = 20;
    /** What a button with a third line takes. */
    static final int TALL_HEIGHT = 29;

    private static final int PADDING = 4;
    /** How much of the label's colour the progress line keeps on the machine panel (0 to 255). */
    private static final int PROGRESS_ALPHA = 176;

    private final List<String> lines;
    private final int splitFrom;

    /**
     * @param splitFrom the first line that says how money divides (#2277), from 1: it and the lines under it are read
     *     before the press and so are never softened. The number of lines where none does
     */
    LinesButton(int x, int y, int width, Component message, List<String> lines, int splitFrom, OnPress onPress) {
        super(x, y, width, heightOf(lines), message, onPress, DEFAULT_NARRATION);
        this.lines = List.copyOf(lines);
        this.splitFrom = splitFrom;
    }

    /** How tall a button of {@code lines} is. */
    static int heightOf(List<String> lines) {
        return lines.size() > 2 ? TALL_HEIGHT : HEIGHT;
    }

    private boolean softened(int line) {
        return line < splitFrom;
    }

    /** The lines as drawn, top to bottom. */
    public List<String> lines() {
        return lines;
    }

    /** The label and every line under it, so that the narrator says the figures a player reads there. */
    @Override
    protected MutableComponent createNarrationMessage() {
        List<String> said = new ArrayList<>(lines);
        if (!getMessage().getString().equals(lines.getFirst())) {
            said.addFirst(getMessage().getString());
        }
        return wrapDefaultNarrationMessage(Component.literal(String.join(", ", said)));
    }

    @Override
    public int panelLabelWidth(Font font) {
        return lines.stream().mapToInt(line -> CrtText.width(font, line)).max().orElse(0);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        boolean lit = isHoveredOrFocused() && active;
        PanelLook panel = PanelLook.current();
        Screen drawn = PanelLook.drawnScreen();
        if (drawn != null) {
            Font panelFont = Minecraft.getInstance().font;
            int labelX = CrtDraw.panelButtonFace(
                    graphics,
                    panel,
                    getX(),
                    getY(),
                    getWidth(),
                    getHeight(),
                    active,
                    lit,
                    panelLabelWidth(panelFont),
                    CrtDraw.pipsFit(panel, panelFont, drawn));
            int ink = panel.labelColor(active, lit);
            // A button's face is 4 pixels shorter than the button (an edge and a rim on each side) and a line of
            // capitals is 6 high, so the two lines sit
            // 2 and 10 pixels down: one clear row above the first and one below the second.
            graphics.text(panelFont, CrtText.of(lines.getFirst()), labelX, getY() + 2, ink, false);
            // The later lines are the label's colour, softened, so they read on a dark button and on a pale one; a
            // button that cannot be pressed has one colour.
            int detail = active ? Colors.withAlpha(ink, PROGRESS_ALPHA) : ink;
            for (int line = 1; line < lines.size(); line++) {
                int y = getY() + 1 + line * panelFont.lineHeight;
                graphics.text(panelFont, CrtText.of(lines.get(line)), labelX, y, softened(line) ? detail : ink, false);
            }
            return;
        }
        graphics.fill(
                getX(), getY(), getRight(), getBottom(), lit ? tuning.hoverFillColor() : tuning.backgroundColor());
        CrtDraw.border(
                graphics, getX(), getY(), getRight(), getBottom(), lit ? tuning.phosphorColor() : tuning.dimColor());
        Font font = Minecraft.getInstance().font;
        int color = active ? tuning.phosphorColor() : tuning.dimColor();
        CrtDraw.glowText(graphics, font, lines.getFirst(), getX() + PADDING, getY() + 1, color);
        for (int line = 1; line < lines.size(); line++) {
            int y = getY() + 2 + line * font.lineHeight;
            CrtDraw.glowText(
                    graphics, font, lines.get(line), getX() + PADDING, y, softened(line) ? tuning.dimColor() : color);
        }
    }
}
