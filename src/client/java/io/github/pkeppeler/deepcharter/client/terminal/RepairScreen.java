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
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;

/**
 * An unrepaired terminal's screen: its part slots, each showing the part that goes there until it is in, over the
 * player's inventory. Beside each slot its part is named, marked when it is in or in the player's pack, and the name
 * shows the part's recipe ({@link PartLinks}, #1944). The text says to insert every part, or, while the terminal before
 * it is broken, which to repair first, and it follows the server when that terminal is repaired while the screen is
 * open. Every placement is the server's to allow ({@link RepairMenu}).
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
                                PartLinks.link(this, font, part, has(slot, part), leftPos + slot.x + LABEL_X, y)));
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
            PartLinks.show(link, part, has(slot, part));
        });
    }

    /** Whether the part is in its slot or in the player's pack. */
    private static boolean has(SlottedMenu.RuleSlot slot, Item part) {
        return slot.hasItem() || PartLinks.held(part);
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
