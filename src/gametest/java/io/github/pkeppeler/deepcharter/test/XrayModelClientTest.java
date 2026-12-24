package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMine;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMineScreen;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the 3D view of a made-up mine (#2292): what a change costs follows the change and not the mine,
 * and a view that does not change is not drawn again. It holds the work, not the time.
 */
public class XrayModelClientTest implements FabricClientGameTest {
    /** A cube and the six that touch it. */
    private static final int CUBES = 7;

    /**
     * The most uploads for it: the regions of those seven, and then, as open space in it says what ore is near space,
     * those of all that touch it at a corner.
     */
    private static final int UPLOADS = 4 + 8;

    /** One call for each of the five kinds of shape in each buffer. */
    private static final int KINDS = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        XrayMine mine = XrayMine.of(1, 1, 3, false);
        XrayMineScreen screen = context.computeOnClient(client -> {
            XrayMineScreen shown = new XrayMineScreen(mine);
            shown.look(new Vec3(110, -XrayMine.DEPTH / 2.0, 0), 30, 15, 2400);
            client.gui.setScreen(shown);
            return shown;
        });
        try {
            whole(context, screen);
            XrayModel.Work first = context.computeOnClient(client -> screen.work());
            require(first.cubes() == mine.cubes(), "each cube should be worked out once: " + first);
            context.waitTicks(2);
            int triangles =
                    context.computeOnClient(client -> screen.stats().load().triangles());
            int draws = context.computeOnClient(client -> screen.stats().load().draws());
            require(triangles > 0, "the mine should show");
            require(draws <= KINDS * screen.buffers(), draws + " draw calls for " + screen.buffers() + " buffers");

            int[] before = context.computeOnClient(client -> screen.stats().frames());
            context.waitTicks(3);
            int[] after = context.computeOnClient(client -> screen.stats().frames());
            require(after[0] > before[0] && after[1] == before[1], "a view at rest was drawn again");

            context.runOnClient(client -> screen.changed(mine.dig(new BlockPos(7, -130, 7))));
            whole(context, screen);
            XrayModel.Work changed = context.computeOnClient(client -> screen.work());
            require(
                    changed.cubes() - first.cubes() <= CUBES && changed.uploads() - first.uploads() <= UPLOADS,
                    "one changed cube cost too much: " + first + " to " + changed);
        } finally {
            context.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
        }
        require(screen.buffers() == 0, "the buffers should go with the view");
    }

    private static void whole(ClientGameTestContext context, XrayMineScreen screen) {
        ClientWait.until(context, "the whole mine", client -> screen.isWhole());
    }
}
