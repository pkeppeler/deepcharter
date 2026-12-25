package io.github.pkeppeler.deepcharter.client.upgrade;

import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItem;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.PartLift;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Registers the upgrade terminal's online screen the tooltip of a part that has no label and the lift line of an engine part. */
public final class UpgradeClientRegistry {
    /** The tooltip lines come after the item's name. */
    private static final int AFTER_NAME = 1;

    /** A label's two lines, tier and serial, come before the lift. */
    private static final int AFTER_LABEL = 3;

    private UpgradeClientRegistry() {}

    /** How a loose part goes on a pod (#2482). The pod screen takes it off the tooltip of a part that is on one. */
    public static Component fitLine() {
        return Component.translatable("item.deepcharter.part.fit").withStyle(ChatFormatting.GRAY);
    }

    public static void register() {
        TerminalScreens.register(TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen::new);
        // A label's own lines come from the PartLabel component; a stack without one has no component to carry them.
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof ComponentItem && !stack.has(ComponentItems.LABEL)) {
                lines.add(AFTER_NAME, Component.translatable("item.deepcharter.part.unlabelled"));
            }
        });
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) ->
                PartLift.line(stack).ifPresent(line -> lines.add(Math.min(AFTER_LABEL, lines.size()), line)));
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            if (stack.getItem() instanceof ComponentItem && stack.has(ComponentItems.LABEL)) {
                lines.add(Math.min(AFTER_LABEL, lines.size()), fitLine());
            }
        });
    }
}
