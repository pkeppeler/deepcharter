package io.github.pkeppeler.deepcharter.client.scanner.xray;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

/** The 3D view in one frame of a screen (#2292), in GUI pixels. */
record XrayRenderState(XrayModel model, XrayCamera camera, XrayOre ore, XrayStats stats, ScreenRectangle bounds)
        implements PictureInPictureRenderState {
    @Override
    public int x0() {
        return bounds.left();
    }

    @Override
    public int x1() {
        return bounds.right();
    }

    @Override
    public int y0() {
        return bounds.top();
    }

    @Override
    public int y1() {
        return bounds.bottom();
    }

    @Override
    public float scale() {
        return 1;
    }

    @Override
    public ScreenRectangle scissorArea() {
        return bounds;
    }
}
