package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/**
 * Vanilla's hotbar under the cockpit (#1457): a seated pilot keeps it, and the held item's name over it, so it can pick dynamite and the other consumables from the
 * seat. Vanilla draws both; this only says where, from the 26.3 {@code Hud}'s own figures, so a popup keeps clear of them ({@link HudKeepClear}) and the cockpit's plate
 * stops above the bar ({@link CockpitHud#plateRows}). On foot nothing is listed: {@link HudKeepClear} lists the mod's own parts, and the vanilla HUD on foot is not one.
 */
public final class SeatedHotbar {
    /** Half the hotbar sprite's width. */
    private static final int HALF = 91;
    /** The selection frame, 24 x 23, stands one pixel out of the 182 x 22 bar on the left, the right and the top. */
    private static final int FRAME = 1;

    private static final int BAR_HEIGHT = 22;
    /** The off-hand slot beside the bar, 29 x 24 from one pixel over the bar's top. */
    private static final int OFFHAND_WIDTH = 29;

    private static final int OFFHAND_HEIGHT = 24;
    /**
     * The attack indicator vanilla draws beside the bar when the option puts it there: 18 x 18, its top 20 over the bottom of the GUI, 6 past the bar's right end for a
     * right-handed player and 22 short of its left end for a left-handed one (the 26.3 {@code Hud.extractItemHotbar}).
     */
    private static final int INDICATOR = 18;

    private static final int INDICATOR_ABOVE = 20;
    private static final int INDICATOR_RIGHT_GAP = 6;
    private static final int INDICATOR_LEFT_GAP = 22;
    /** The held item's name: its text this far over the bottom of the GUI, 14 lower for a player who cannot be hurt, with a backdrop of 2 round it. */
    private static final int NAME_ABOVE = 59;

    private static final int NAME_DROP_UNHURT = 14;
    private static final int BACKDROP = 2;

    private SeatedHotbar() {}

    private static final HudKeepClear.Source HELD_NAME = SeatedHotbar::keepClearHeldName;

    static void init() {
        SlagSlotHud.init();
        // hud-top-ok: the hotbar and held name sit at the bottom
        HudKeepClear.register(SeatedHotbar::keepClear);
        HudKeepClear.register(HELD_NAME);
        // The held item's name steps aside for a transmission: on a short GUI the panel has no room that is not on it
        // (#1476), and the name only echoes the slot the hotbar already shows.
        HudKeepClear.yields(HELD_NAME);
        // keep-clear-ok: vanilla's own name, which HELD_NAME registers; left out only under a transmission
        HudElementRegistry.replaceElement(VanillaHudElements.HELD_ITEM_TOOLTIP, vanilla -> (graphics, deltaTracker) -> {
            Minecraft client = Minecraft.getInstance();
            if (!underTransmission(client, graphics.guiWidth(), graphics.guiHeight())) {
                vanilla.extractRenderState(graphics, deltaTracker);
            }
        });
    }

    /** The bar with its selection frame on a GUI {@code guiWidth} x {@code guiHeight}: centred on the bottom edge. */
    public static HudKeepClear.Rect bar(int guiWidth, int guiHeight) {
        int top = guiHeight - BAR_HEIGHT - FRAME;
        return new HudKeepClear.Rect(
                "hotbar", guiWidth / 2 - HALF - FRAME, top, 2 * (HALF + FRAME), BAR_HEIGHT + FRAME);
    }

    /**
     * What vanilla draws along the bottom edge of a GUI {@code guiWidth} x {@code guiHeight} for {@code client}'s player: the bar, the off-hand slot when the off hand
     * holds something, and the attack indicator's place when the option puts it beside the bar. The plate stops above these ({@link CockpitHud#plateRows}) and a popup
     * keeps clear of them, from this one list. The indicator is listed whenever the option is on, not only while it fills after a swing, so neither the plate nor a popup
     * moves with every swing.
     */
    public static List<HudKeepClear.Rect> slots(Minecraft client, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        if (player == null) {
            return List.of(bar(guiWidth, guiHeight));
        }
        List<HudKeepClear.Rect> slots = new ArrayList<>(slots(
                player.getMainArm(),
                !player.getOffhandItem().isEmpty(),
                client.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR,
                guiWidth,
                guiHeight));
        SlagSlotHud.rect(client, guiWidth, guiHeight).ifPresent(slots::add);
        return slots;
    }

    /** {@link #slots(Minecraft, int, int)} for a player whose main arm is {@code mainArm}, with or without an off-hand item and the hotbar's attack indicator. */
    public static List<HudKeepClear.Rect> slots(
            HumanoidArm mainArm, boolean offhandHeld, boolean attackIndicator, int guiWidth, int guiHeight) {
        HudKeepClear.Rect bar = bar(guiWidth, guiHeight);
        List<HudKeepClear.Rect> slots = new ArrayList<>(List.of(bar));
        int centre = guiWidth / 2;
        boolean offhandLeft = mainArm.getOpposite() == HumanoidArm.LEFT;
        if (offhandHeld) {
            slots.add(new HudKeepClear.Rect(
                    "off-hand slot",
                    offhandLeft ? centre - HALF - OFFHAND_WIDTH : centre + HALF,
                    bar.y(),
                    OFFHAND_WIDTH,
                    OFFHAND_HEIGHT));
        }
        if (attackIndicator) {
            slots.add(new HudKeepClear.Rect(
                    "attack indicator",
                    offhandLeft ? centre + HALF + INDICATOR_RIGHT_GAP : centre - HALF - INDICATOR_LEFT_GAP,
                    guiHeight - INDICATOR_ABOVE,
                    INDICATOR,
                    INDICATOR));
        }
        return slots;
    }

    /** While the cockpit is up: the {@link #slots}. */
    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        if (client.player != null
                && CockpitHud.seated(client, guiWidth, guiHeight).isPresent()) {
            into.addAll(slots(client, guiWidth, guiHeight));
        }
    }

    /**
     * While the cockpit is up, the held item's name whenever a slot holds an item and no transmission is over it. The
     * name fades a moment after a pick, but it is listed for as long as the item is held, so a popup does not jump up
     * and down as it comes and goes.
     */
    private static void keepClearHeldName(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        drawnName(client, guiWidth, guiHeight).ifPresent(into::add);
    }

    /** The seated pilot's held item's name where it is drawn; empty on foot and under a transmission. */
    public static Optional<HudKeepClear.Rect> drawnName(Minecraft client, int guiWidth, int guiHeight) {
        return heldName(client, guiWidth, guiHeight).filter(name -> !overPanel(client, guiWidth, guiHeight, name));
    }

    /** Whether the seated pilot's held item's name is where a transmission's panel is, so it is not drawn. */
    private static boolean underTransmission(Minecraft client, int guiWidth, int guiHeight) {
        return heldName(client, guiWidth, guiHeight)
                .filter(name -> overPanel(client, guiWidth, guiHeight, name))
                .isPresent();
    }

    private static boolean overPanel(Minecraft client, int guiWidth, int guiHeight, HudKeepClear.Rect name) {
        return TransmissionHud.panel(client, guiWidth, guiHeight)
                .filter(name::overlaps)
                .isPresent();
    }

    /** Where vanilla draws the held item's name, with its backdrop, while the cockpit is up and a slot holds one. */
    private static Optional<HudKeepClear.Rect> heldName(Minecraft client, int guiWidth, int guiHeight) {
        LocalPlayer player = client.player;
        if (player == null || CockpitHud.seated(client, guiWidth, guiHeight).isEmpty()) {
            return Optional.empty();
        }
        ItemStack held = player.getInventory().getSelectedItem();
        if (held.isEmpty()) {
            return Optional.empty();
        }
        int width = client.font.width(name(held));
        boolean unhurt = client.gameMode != null && !client.gameMode.canHurtPlayer();
        int top = guiHeight - NAME_ABOVE + (unhurt ? NAME_DROP_UNHURT : 0);
        return Optional.of(new HudKeepClear.Rect(
                "held item name",
                (guiWidth - width) / 2 - BACKDROP,
                top - BACKDROP,
                width + 2 * BACKDROP,
                client.font.lineHeight + 2 * BACKDROP));
    }

    /** The held item's name as vanilla writes it: in its rarity's colour, italic when it was renamed. */
    private static Component name(ItemStack held) {
        MutableComponent name = Component.empty()
                .append(held.getHoverName())
                .withStyle(held.getRarity().color());
        return held.has(DataComponents.CUSTOM_NAME) ? name.withStyle(ChatFormatting.ITALIC) : name;
    }
}
