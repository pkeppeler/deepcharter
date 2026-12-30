package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFitter;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/**
 * The slag rack as an item slot by the hotbar (#2274), for a rider of a pod that has a use for slag brick: a spoil
 * hopper, a liner or a heat shield, or brick in the rack. It shows the brick, how many the rack holds, and to the pilot
 * the key that lays it. It sits on the side of the bar the off-hand slot is not on, past the attack indicator's place,
 * and {@link SeatedHotbar} lists it for {@link HudKeepClear} with the rest of the bottom edge.
 */
public final class SlagSlotHud {
    /** Vanilla's off-hand slot, 29 x 24 with its gap to the bar, as the slot right of it, for a right-handed player. */
    public static final Identifier RIGHT_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_offhand_right");

    private static final Identifier LEFT_SPRITE = Identifier.withDefaultNamespace("hud/hotbar_offhand_left");
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "slag_slot");
    private static final int WIDTH = 29;
    private static final int HEIGHT = 24;
    /** Half the hotbar sprite's width. */
    private static final int HALF = 91;
    /** How far the slot moves out to leave the attack indicator its place. */
    private static final int INDICATOR = 24;

    private static final int KEY_GAP = 2;

    private SlagSlotHud() {}

    static void init() {
        // keep-clear-ok: SeatedHotbar lists this slot's rect with the rest of the bottom edge
        // hud-top-ok: the slot sits beside the hotbar at the bottom
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, ID, SlagSlotHud::extract);
    }

    /** What the slot shows: the slag brick in the rack, and the lining key's name for the pilot, else empty. */
    public record Reading(int bricks, Optional<Component> key) {}

    /** The local player's reading; empty on foot, and for a pod with no use for slag brick. */
    public static Optional<Reading> reading(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || !(player.getVehicle() instanceof PodEntity pod)) {
            return Optional.empty();
        }
        int bricks = PodLining.of(pod).bricks();
        if (bricks == 0 && !PodLining.usesBrick(pod)) {
            return Optional.empty();
        }
        // The key is the fitter's while they are on watch (#713): the pilot's press would be refused.
        boolean lays = pod.getControllingPassenger() == player
                && PodFitter.of(pod).by().isEmpty();
        Optional<Component> key = lays && !LiningKeys.LINE.isUnbound()
                ? Optional.of(LiningKeys.LINE.getTranslatedKeyMessage())
                : Optional.empty();
        return Optional.of(new Reading(bricks, key));
    }

    /** Where the slot and its key sit on a GUI {@code guiWidth} x {@code guiHeight}; empty when it is not drawn. */
    public static Optional<HudKeepClear.Rect> rect(Minecraft client, int guiWidth, int guiHeight) {
        return reading(client).map(reading -> {
            int key =
                    reading.key().map(name -> KEY_GAP + client.font.width(name)).orElse(0);
            int slot = slotLeft(client, guiWidth);
            // Less the sprite's blank column on the bar's side, where the selection frame reaches.
            return new HudKeepClear.Rect(
                    "slag brick slot",
                    onRight(client) ? slot + 1 : slot - key,
                    guiHeight - HEIGHT + 1,
                    WIDTH - 1 + key,
                    HEIGHT - 1);
        });
    }

    private static boolean onRight(Minecraft client) {
        return client.player == null || client.player.getMainArm() == HumanoidArm.RIGHT;
    }

    private static int slotLeft(Minecraft client, int guiWidth) {
        int out = client.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR ? INDICATOR : 0;
        return onRight(client) ? guiWidth / 2 + HALF + out : guiWidth / 2 - HALF - WIDTH - out;
    }

    private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        Optional<Reading> reading = reading(client);
        if (reading.isEmpty()) {
            return;
        }
        Font font = client.font;
        boolean right = onRight(client);
        int left = slotLeft(client, graphics.guiWidth());
        int top = graphics.guiHeight() - HEIGHT + 1;
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, right ? RIGHT_SPRITE : LEFT_SPRITE, left, top, WIDTH, HEIGHT);
        int itemX = right ? left + 10 : left + 3;
        int itemY = top + 4;
        ItemStack brick = new ItemStack(SlagBrick.item());
        graphics.item(brick, itemX, itemY);
        int bricks = reading.get().bricks();
        if (bricks > 0) {
            graphics.itemDecorations(font, brick, itemX, itemY, String.valueOf(bricks));
        } else {
            // An empty rack: a brick under half the ghost veil and an amber 0, so it reads as none and not as one.
            int veil = CrtTuning.current().ghostVeilColor();
            int faded = ARGB.color(ARGB.alpha(veil) / 2, veil); // colour-ok: the theme's veil at half alpha
            graphics.fill(itemX, itemY, itemX + 16, itemY + 16, faded);
            String none = String.valueOf(bricks);
            graphics.text(
                    font,
                    none,
                    itemX + 17 - font.width(none),
                    itemY + 9,
                    CrtTuning.current().refusalColor());
        }
        reading.get().key().ifPresent(key -> {
            int x = right ? left + WIDTH + KEY_GAP : left - KEY_GAP - font.width(key);
            graphics.text(
                    font,
                    key,
                    x,
                    itemY + (16 - font.lineHeight) / 2 + 1,
                    CrtTuning.current().phosphorColor());
        });
    }
}
