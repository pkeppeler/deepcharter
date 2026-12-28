package io.github.pkeppeler.deepcharter.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelScreen;
import io.github.pkeppeler.deepcharter.menu.SlotRule;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * The CRT screen of a {@link SlottedMenu}: the terminal's backdrop or machine panel, its title, a typed intro, a frame
 * round every slot, and under the scanlines the items. An empty typed slot shows its rule's ghost, the item that goes
 * there under a veil, with its name beside it; the menu's last refusal shows under the typed slots. The menu's slot
 * positions are measured from the top left of the content area.
 *
 * <p>Colours come from {@link CrtTuning}, so a resource pack restyles the screen as it does every terminal.
 */
public abstract class CrtMenuScreen<M extends SlottedMenu> extends AbstractContainerScreen<M> implements PanelScreen {
    private static final int MARGIN = 24;
    private static final double SECONDS_PER_TICK = 1.0 / 20.0;
    protected static final int SLOT = 18;
    /** Pixels from a typed slot's left edge to the name beside it. */
    protected static final int LABEL_X = SLOT + 4;
    /** Pixels from the top of the content to the first line of the intro: the title and its rule. */
    private static final int INTRO_Y = 23;

    private final Typewriter.LetterHook hook;
    private Typewriter intro;
    /** Whether vanilla's slot code gets the press of the button now down: no widget was under it. */
    private boolean slotPress;

    protected CrtMenuScreen(M menu, Inventory inventory, Component title, Component intro, Typewriter.LetterHook hook) {
        super(menu, inventory, title, SlottedMenu.INVENTORY_WIDTH, SlottedMenu.INVENTORY_HEIGHT);
        this.hook = hook;
        this.intro = new Typewriter(intro.getString(), hook);
    }

    /** Types {@code text} afresh in place of the intro, when it says something else. */
    protected final void retype(Component text) {
        if (!text.getString().equals(intro.text())) {
            intro = new Typewriter(text.getString(), hook);
        }
    }

    /** The intro's typewriter, which types on each tick. */
    // test-seam: a client test waits for the intro to type out before it reads the screen, as with TerminalViewScreen
    public final Typewriter typewriter() {
        return intro;
    }

    @Override
    protected void init() {
        super.init();
        // A press whose release another screen took is over.
        slotPress = false;
        leftPos = contentLeft();
        topPos = contentTop();
    }

    /** The x where content starts: the panel's left inset, or the margin without the panel. */
    private int contentLeft() {
        return PanelLook.drawn() ? PanelLook.current().content().left() : MARGIN;
    }

    /** The y where content starts: the panel's top inset, or the margin without the panel. */
    private int contentTop() {
        return PanelLook.drawn() ? PanelLook.current().content().top() : MARGIN;
    }

    /** The x where content ends. */
    protected final int contentRight() {
        return width - (PanelLook.drawn() ? PanelLook.current().content().right() : MARGIN);
    }

    private int contentBottom() {
        return height - (PanelLook.drawn() ? PanelLook.current().content().bottom() : MARGIN);
    }

    /**
     * Vanilla takes a release whose press its slot code never saw for a click with the stack on the cursor, which puts
     * it down or, off the content, throws it. So a release is vanilla's only after a press on no widget. A subclass
     * that takes a press for something of its own returns without calling this, and is covered too.
     */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        slotPress = getChildAt(event.x(), event.y()).isEmpty();
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean forSlots = slotPress;
        slotPress = false;
        if (forSlots) {
            return super.mouseReleased(event);
        }
        // The widget under the press still hears of its release, as from any screen.
        if (isDragging() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            setDragging(false);
            GuiEventListener focused = getFocused();
            if (focused != null) {
                focused.mouseReleased(event);
            }
        }
        return true;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        // A hidden intro waits: else it would type, and sound, with nothing on the screen.
        if (introShown()) {
            intro.advance(SECONDS_PER_TICK);
        }
    }

    /** A click anywhere off the content area, not only off the inventory, drops what the cursor holds. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top) {
        return mouseX < contentLeft() || mouseX >= contentRight() || mouseY < contentTop() || mouseY >= contentBottom();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (PanelLook.drawn()) {
            CrtDraw.panelBackground(graphics, PanelLook.current(), width, height);
        } else {
            CrtDraw.backdrop(graphics, 0, 0, width, height);
        }
        CrtTuning tuning = CrtTuning.current();
        for (Slot slot : menu.slots) {
            if (!slot.isActive()) {
                continue;
            }
            int x = leftPos + slot.x;
            int y = topPos + slot.y;
            CrtDraw.border(graphics, x - 1, y - 1, x + SLOT - 1, y + SLOT - 1, tuning.dimColor());
            if (slot instanceof SlottedMenu.RuleSlot typed && !slot.hasItem()) {
                typed.rule().ghost().filter(ghost -> !ghost.icon().isEmpty()).ifPresent(ghost -> {
                    graphics.fakeItem(ghost.icon(), x, y);
                    graphics.fill(x, y, x + SLOT - 2, y + SLOT - 2, tuning.ghostVeilColor());
                });
            }
        }
        extractText(graphics);
    }

    /** The title, the intro, each typed slot's name and the refusal, measured from the content's top left. */
    private void extractText(GuiGraphicsExtractor graphics) {
        CrtTuning tuning = CrtTuning.current();
        CrtDraw.header(graphics, font, title.getString().toUpperCase(Locale.ROOT), leftPos, topPos, contentRight());
        if (introShown()) {
            wrappedText(graphics, intro.visible(), topPos + introTop(), tuning.phosphorColor());
        }
        int below = 0;
        for (SlottedMenu.RuleSlot slot : menu.ruleSlots()) {
            below = Math.max(below, slot.y + SLOT);
            SlotRule rule = slot.rule();
            if (labelsBeside() && rule.ghost().isPresent()) {
                String name = rule.ghost().get().label().getString().toUpperCase(Locale.ROOT);
                int color = slot.hasItem() ? tuning.phosphorColor() : tuning.dimColor();
                int y = topPos + slot.y + (SLOT - font.lineHeight) / 2;
                CrtDraw.glowText(graphics, font, name, leftPos + slot.x + LABEL_X, y, color);
            }
        }
        int refusalY = topPos + refusalTop(below);
        Optional<Component> refusal = menu.refusal();
        if (refusal.isPresent()) {
            String said = refusal.get().getString().toUpperCase(Locale.ROOT);
            wrappedText(graphics, said, refusalY, tuning.refusalColor());
        } else {
            idleLine().ifPresent(line -> wrappedText(graphics, line.getString(), refusalY, tuning.dimColor()));
        }
    }

    /** Draws {@code text} from the content's left edge at the screen's {@code y}, wrapped at the content's right. */
    protected final void wrappedText(GuiGraphicsExtractor graphics, String text, int y, int color) {
        for (String line : CrtText.wrap(font, text, contentRight() - leftPos)) {
            CrtDraw.glowText(graphics, font, line, leftPos, y, color);
            y += font.lineHeight + CrtTuning.current().lineSpacing();
        }
    }

    /** The y of the intro's first line, from the content's top: by default under the title's rule. */
    protected int introTop() {
        return INTRO_Y;
    }

    /** Whether the intro shows now. A screen that puts it on a shared line hides it while that line is in use. */
    protected boolean introShown() {
        return true;
    }

    /** What the refusal line says while there is no refusal: nothing, unless the screen has a hint to give there. */
    protected Optional<Component> idleLine() {
        return Optional.empty();
    }

    /**
     * Whether each typed slot with a ghost has its name drawn beside it. A screen whose slots sit side by side, with no
     * room for a name, turns this off and names them another way.
     */
    protected boolean labelsBeside() {
        return true;
    }

    /**
     * The y of the refusal line, from the content's top, given {@code below}, the bottom of the lowest typed slot: by
     * default just under it. A screen with typed slots under its refusal line puts it higher.
     */
    protected int refusalTop(int below) {
        return below + 1;
    }

    /** The panel draws its own title and labels, so nothing is left for the default ones. */
    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {}

    /**
     * The glass and the scanlines go over the slots and their items; the carried item and the tooltip stay clear of
     * them.
     */
    @Override
    public void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractContents(graphics, mouseX, mouseY, partialTick);
        if (PanelLook.drawn()) {
            CrtDraw.panelGlass(graphics, PanelLook.current(), width, height);
        } else {
            CrtDraw.scanlines(graphics, width, height);
        }
    }

    /**
     * The terminal fills the window, as a {@link CrtScreen} does, so the HUD is not drawn under it, as it is under a
     * container screen by default.
     */
    @Override
    public boolean isInGameUi() {
        return false;
    }

    /** The narrator reads the intro in full, not the part typed so far. */
    @Override
    public Component getNarrationMessage() {
        return Component.literal(super.getNarrationMessage().getString() + ". " + intro.text());
    }
}
