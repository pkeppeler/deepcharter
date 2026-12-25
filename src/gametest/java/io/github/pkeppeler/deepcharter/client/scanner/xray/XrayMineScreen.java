package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import java.util.Optional;
import java.util.function.LongFunction;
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
        this(mine::cube, new LongArrayList(mine.sections()));
    }

    XrayMineScreen(LongFunction<Optional<Supplier<short[]>>> cubes, LongCollection sections) {
        super(Component.empty());
        XrayModel.Source source = new XrayModel.Source() {
            @Override
            public Optional<Supplier<short[]>> cube(long section) {
                return cubes.apply(section);
            }

            @Override
            public XrayPalette palette() {
                return XrayMine.PALETTE;
            }
        };
        model = new XrayModel(source, BlockPos.ZERO, XrayLook.current());
        model.begin(sections, Vec3.ZERO);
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

    public boolean isRefused() {
        return model.isRefused();
    }

    /** The walls of tunnels and lava on the graphics card. */
    public int walls() {
        return quads(XrayRegion.Layer.NEAR_SOLID);
    }

    /** The marks of ore near open space, and of the rest. */
    public int[] ores() {
        return new int[] {quads(XrayRegion.Layer.NEAR_ORE), quads(XrayRegion.Layer.NEAR_DEEP_ORE)};
    }

    private int quads(XrayRegion.Layer layer) {
        return model.regions().values().stream()
                .mapToInt(region -> region.quads(layer))
                .sum();
    }

    public int regions() {
        return model.regions().size();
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
        XrayView.letGo();
    }
}
