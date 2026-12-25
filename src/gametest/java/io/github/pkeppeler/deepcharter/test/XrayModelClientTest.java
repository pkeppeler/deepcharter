package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayBench;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayFaults;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMine;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMineScreen;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for the 3D view of a made-up mine (#2292): what a change costs follows the change and not the mine,
 * a view that does not change is not drawn again, what arrives while a worker is at it is not lost, and what fails
 * or ends empty is let go. It holds the work, not the time.
 */
public class XrayModelClientTest implements FabricClientGameTest {
    /** A cube and the six that touch it. */
    private static final int CUBES = 7;

    /**
     * The most uploads for it: the regions of those seven, and then, as open space in it says what ore is near space,
     * those of all that touch it at a corner.
     */
    private static final int UPLOADS = 4 + 8;

    /** One call for each of the seven kinds of shape in each buffer. */
    private static final int KINDS = 7;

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
        letGo(context, screen);
        aCubeThatArrivesLateLeavesNoWallAndNoHiddenOre(context);
        whatFailsRefusesTheView(context);
        aRegionWithNothingLeftIsLetGo(context);
    }

    private static void letGo(ClientGameTestContext context, XrayMineScreen screen) {
        require(screen.buffers() == 0, "the buffers should go with the view");
        List<String> held = context.computeOnClient(client -> XrayFaults.held());
        require(held.isEmpty(), "the drawing still holds " + held);
    }

    /** A worker is held up with one cube while the one beside it arrives, in the same region and in the next. */
    private static void aCubeThatArrivesLateLeavesNoWallAndNoHiddenOre(ClientGameTestContext context) {
        XrayMineScreen both =
                shown(context, new XrayBench().tunnel(XrayBench.at(0)).tunnel(XrayBench.at(1)));
        whole(context, both);
        int expected = XrayBench.walls(both);
        XrayBench bench = new XrayBench().tunnel(XrayBench.at(0)).hold(XrayBench.at(0));
        XrayMineScreen late = shown(context, bench);
        ClientWait.until(
                context, "the first cube at work", client -> late.work().cubes() == 1);
        bench.tunnel(XrayBench.at(1));
        context.runOnClient(client -> late.changed(XrayBench.at(1)));
        bench.release();
        whole(context, late);
        int walls = XrayBench.walls(late);
        require(walls == expected, walls + " walls, and not " + expected);

        // The ore is at the east side of the last cube of a region, the tunnel in the first of the next, and the first
        // region is held up by a cube at its other end until the second is done.
        XrayBench border = new XrayBench()
                .tunnel(XrayBench.at(0))
                .hold(XrayBench.at(0))
                .ore(XrayBench.at(7))
                .tunnel(XrayBench.at(8));
        XrayMineScreen split = shown(context, border);
        ClientWait.until(context, "the tunnel's region", client -> split.regions() == 1);
        border.release();
        whole(context, split);
        int[] ores = XrayBench.ores(split);
        require(ores[0] == 1 && ores[1] == 0, "ore beside a tunnel is " + ores[0] + " near and " + ores[1] + " deep");
    }

    private static void whatFailsRefusesTheView(ClientGameTestContext context) {
        XrayBench bench = new XrayBench().tunnel(XrayBench.at(0)).fail(XrayBench.at(40));
        XrayMineScreen screen = shown(context, bench);
        ClientWait.until(context, "the view refused", client -> screen.isRefused());
        require(screen.buffers() == 0, "a refused view should keep no buffers");
        context.runOnClient(client -> screen.changed(XrayBench.at(0)));
        context.waitTicks(2);
        require(screen.isWhole() && screen.buffers() == 0, "a refused view should take in nothing more");
        require(
                context.computeOnClient(client -> XrayFaults.held()).isEmpty(),
                "the drawing of a refused view should hold nothing");
    }

    private static void aRegionWithNothingLeftIsLetGo(ClientGameTestContext context) {
        XrayBench bench = new XrayBench().tunnel(XrayBench.at(0)).tunnel(XrayBench.at(40));
        XrayMineScreen screen = shown(context, bench);
        whole(context, screen);
        require(screen.regions() == 2, "two cubes far apart are two regions, not " + screen.regions());
        bench.remove(XrayBench.at(40));
        context.runOnClient(client -> screen.changed(XrayBench.at(40)));
        whole(context, screen);
        require(!screen.isRefused() && screen.regions() == 1, "the empty region should go: " + screen.regions());
        context.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
        letGo(context, screen);
    }

    private static XrayMineScreen shown(ClientGameTestContext context, XrayBench bench) {
        return context.computeOnClient(client -> {
            XrayMineScreen screen = bench.screen();
            client.gui.setScreen(screen);
            return screen;
        });
    }

    private static void whole(ClientGameTestContext context, XrayMineScreen screen) {
        ClientWait.until(context, "the whole mine", client -> screen.isWhole());
    }
}
