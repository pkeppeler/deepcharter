package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** The 3D view (#2292) of a made-up mine on the whole screen, with its costs. */
public final class XrayMineScreen extends Screen {
    private final XrayModel model;
    private final XrayStats stats = new XrayStats();
    private XrayCamera camera;
    private XrayOre ore = XrayOre.ALL;

    public XrayMineScreen(XrayMine mine) {
        super(Component.empty());
        XrayModel.Source source = new XrayModel.Source() {
            @Override
            public Optional<Supplier<short[]>> cube(long section) {
                return mine.cube(section);
            }

            @Override
            public XrayPalette palette() {
                return XrayMine.PALETTE;
            }
        };
        model = new XrayModel(source, BlockPos.ZERO, XrayLook.current());
        mine.sections().forEach(model::arrived);
        camera = new XrayCamera(Vec3.ZERO, 0, 0, 100);
    }

    public void look(Vec3 middle, float yaw, float pitch, float distance) {
        camera = new XrayCamera(middle, yaw, pitch, distance);
    }

    public void show(XrayOre shown) {
        ore = shown;
    }

    public void changed(long section) {
        model.arrived(section);
    }

    public boolean isWhole() {
        return model.isWhole();
    }

    public XrayModel.Work work() {
        return model.work();
    }

    /** The buffers held on the graphics card. */
    public int buffers() {
        return model.heap().buffers().size();
    }

    public XrayStats stats() {
        return stats;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        XrayView.draw(graphics, model, camera, ore, stats, new ScreenRectangle(0, 0, width, height));
    }

    @Override
    public void removed() {
        model.close();
    }
}
