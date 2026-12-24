package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.client.ui.mixin.GuiGraphicsStateAccess;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** The door to the 3D view of the explored mine (#2292) for a screen. */
public final class XrayView {
    private XrayView() {}

    public static void init() {
        PictureInPictureRendererRegistry.register(_ -> new XrayRenderer());
    }

    /** Draws {@code model} as {@code camera} sees it in {@code bounds}, GUI pixels of the screen. */
    public static void draw(
            GuiGraphicsExtractor graphics,
            XrayModel model,
            XrayCamera camera,
            XrayOre ore,
            XrayStats stats,
            ScreenRectangle bounds) {
        ((GuiGraphicsStateAccess) graphics)
                .deepcharter$guiRenderState()
                .addPicturesInPictureState(new XrayRenderState(model, camera, ore, stats, bounds));
    }
}
