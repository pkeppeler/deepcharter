package io.github.pkeppeler.deepcharter.client.ore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pkeppeler.deepcharter.ore.LoadTooltip;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Gives the Ore/Fuel status its own line and tooltip in the inventory's effect list (#1952, ADR 0164): the slowdown in
 * place of the time left (a "∞"), and a tooltip of the carried mass, the slowdown, what counts and the fix. Target: the
 * call of {@code EffectsInInventory.extractText} in {@code extractEffects}, which takes the time left as an argument.
 * Vanilla shows a tooltip only for a clipped name or the compact list, and the first tooltip set in a frame wins, so
 * for this one status the call is made with the mouse out of reach and the tooltip is set here, over the same box
 * vanilla tests. Every other effect goes through untouched.
 */
@Mixin(EffectsInInventory.class)
public abstract class EffectsInInventoryLoadMixin {
    @WrapOperation(
            method = "extractEffects(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Ljava/util/Collection;IIIII)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/client/gui/screens/inventory/EffectsInInventory;extractText("
                                    + "Lnet/minecraft/client/gui/GuiGraphicsExtractor;"
                                    + "Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/Component;"
                                    + "Lnet/minecraft/client/gui/Font;IIIIII)V"))
    private void deepcharter$loadTooltip(
            EffectsInInventory list,
            GuiGraphicsExtractor graphics,
            Component name,
            Component duration,
            Font font,
            int x,
            int y,
            int width,
            int height,
            int mouseX,
            int mouseY,
            Operation<Void> original,
            @Local MobEffectInstance effect) {
        @Nullable LocalPlayer player = Minecraft.getInstance().player;
        Optional<List<Component>> lines = player == null ? Optional.empty() : LoadTooltip.lines(effect, name, player);
        Optional<Component> slower = player == null ? Optional.empty() : LoadTooltip.listLine(effect, player);
        if (lines.isEmpty() || slower.isEmpty()) {
            original.call(list, graphics, name, duration, font, x, y, width, height, mouseX, mouseY);
            return;
        }
        original.call(
                list, graphics, name, slower.get(), font, x, y, width, height, Integer.MIN_VALUE, Integer.MIN_VALUE);
        if (mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height) {
            // lang-fit: tooltip
            graphics.setTooltipForNextFrame(font, lines.get(), Optional.empty(), mouseX, mouseY);
        }
    }
}
