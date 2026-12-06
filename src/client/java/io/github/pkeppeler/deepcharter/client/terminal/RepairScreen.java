package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtMenuScreen;
import io.github.pkeppeler.deepcharter.menu.SlotRule;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.terminal.RepairMenu;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;

/**
 * An unrepaired terminal's screen: its part slots, each showing the part that goes there until it is in, over the
 * player's inventory. Beside each slot its part is named, marked fitted, in the pack or neither, and the name shows
 * the part's recipe ({@link PartLinks}, #1944); the line under the slots says so. The text says to insert every part,
 * or, while the terminal before it is broken, which to repair first, and it follows the server when that terminal is
 * repaired while the screen is open. Every placement is the server's to allow ({@link RepairMenu}).
 */
public final class RepairScreen extends CrtMenuScreen<RepairMenu> {
    /** Each typed slot with a part, and the link that names it. */
    private final Map<SlottedMenu.RuleSlot, CrtButton> links = new LinkedHashMap<>();

    public RepairScreen(RepairMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, intro(menu), new TypewriterSound());
    }

    @Override
    protected void init() {
        super.init();
        links.clear();
        for (SlottedMenu.RuleSlot slot : menu.ruleSlots()) {
            slot.rule().ghost().map(SlotRule.Ghost::icon).ifPresent(icon -> {
                Item part = icon.getItem();
                int y = topPos + slot.y + (SLOT - PartLinks.height(font)) / 2 - 1;
                links.put(
                        slot,
                        addRenderableWidget(
                                PartLinks.link(this, font, part, have(slot, part), leftPos + slot.x + LABEL_X, y)));
            });
        }
    }

    /** The links name the parts in place of the plain labels. */
    @Override
    protected boolean labelsBeside() {
        return false;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        retype(intro(menu));
        links.forEach((slot, link) -> {
            Item part = slot.rule().ghost().orElseThrow().icon().getItem();
            PartLinks.show(link, part, have(slot, part));
        });
    }

    /** What the player has of the part: fitted in its slot, in the pack, or neither. */
    private static PartLinks.Have have(SlottedMenu.RuleSlot slot, Item part) {
        if (slot.hasItem()) {
            return PartLinks.Have.FITTED;
        }
        return PartLinks.held(part) ? PartLinks.Have.HELD : PartLinks.Have.MISSING;
    }

    /**
     * Under the slots, while no refusal stands there: what the marks mean and what a name does, since this screen
     * draws no tips; on a window too small for the recipe console, where the recipes are instead.
     */
    @Override
    protected Optional<Component> idleLine() {
        return Optional.of(Component.translatable(
                PartLinks.roomForRecipes(this)
                        ? "screen.deepcharter.terminal.parts_hint"
                        : "screen.deepcharter.terminal.parts_hint_no_room"));
    }

    private static Component intro(RepairMenu menu) {
        if (menu.unlocked()) {
            return Component.translatable("screen.deepcharter.terminal.offline");
        }
        TerminalType first = menu.type().prerequisite().orElseThrow();
        return Component.translatable(
                "screen.deepcharter.terminal.offline_locked",
                Component.translatable(first.block().getDescriptionId())
                        .getString()
                        .toUpperCase(Locale.ROOT));
    }
}
