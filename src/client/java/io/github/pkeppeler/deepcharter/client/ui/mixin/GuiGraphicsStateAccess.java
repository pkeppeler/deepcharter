package io.github.pkeppeler.deepcharter.client.ui.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What a screen draws this frame, to which a picture of our own is added as the game adds an entity's. */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsStateAccess {
    @Accessor("guiRenderState")
    GuiRenderState deepcharter$guiRenderState();
}
