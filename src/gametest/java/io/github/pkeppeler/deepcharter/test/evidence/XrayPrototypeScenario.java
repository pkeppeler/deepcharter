package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMine;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMineScreen;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOre;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "xray-prototype" for #2292: the 3D view of made-up mines, one as large as a usual campaign leaves
 * it, with what it costs in the log. On a real machine the log's frame times are that machine's.
 */
public class XrayPrototypeScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(XrayPrototypeScenario.class);
    private static final int TURN_FRAMES = 60;

    @Override
    protected String name() {
        return "xray-prototype";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        mine(context, "shafts", XrayMine.of(4, 2, 3, false));
        mine(context, "campaign", XrayMine.of(12, 5, 3, false));
        mine(context, "all-round", XrayMine.of(2, 1, 3, true));
    }

    private void mine(ClientGameTestContext context, String name, XrayMine mine) {
        LOGGER.info(
                "x-ray {}: {} blocks travelled, {} cubes, {} B packed",
                name,
                mine.travelled(),
                mine.cubes(),
                mine.bytes());
        XrayMineScreen screen = context.computeOnClient(client -> {
            XrayMineScreen shown = new XrayMineScreen(mine);
            client.gui.setScreen(shown);
            return shown;
        });
        look(context, screen, new Vec3(330, -XrayMine.DEPTH / 2.0, 150), 35, 15, 2400);
        long start = System.nanoTime();
        ClientWait.until(context, "the whole mine", client -> screen.isWhole());
        LOGGER.info("x-ray {}: built in {} ms, {}", name, (System.nanoTime() - start) / 1_000_000, screen.work());

        still(context, screen, name, "whole");
        context.runOnClient(client -> screen.show(XrayOre.NEAR));
        still(context, screen, name, "whole-near-ore");
        look(context, screen, new Vec3(110, -300, 0), 30, 25, 520);
        still(context, screen, name, "levels-near-ore");
        context.runOnClient(client -> screen.show(XrayOre.ALL));
        still(context, screen, name, "levels");
        look(context, screen, new Vec3(20, -125, 0), 40, 30, 130);
        still(context, screen, name, "near");

        XrayModel.Work before = context.computeOnClient(client -> screen.work());
        context.runOnClient(client -> screen.changed(mine.dig(new BlockPos(6, -130, 6))));
        ClientWait.until(context, "the whole mine", client -> screen.isWhole());
        XrayModel.Work after = context.computeOnClient(client -> screen.work());
        LOGGER.info(
                "x-ray {}: one changed cube: {} cubes, {} ms on the workers, {} uploads, {} B",
                name,
                after.cubes() - before.cubes(),
                (after.workerNanos() - before.workerNanos()) / 1e6,
                after.uploads() - before.uploads(),
                after.uploadedBytes() - before.uploadedBytes());

        for (int i = 0; i < TURN_FRAMES; i++) {
            look(context, screen, new Vec3(330, -XrayMine.DEPTH / 2.0, 150), 6 * i, 15, 2400);
            frame(context);
        }
        LOGGER.info(
                "x-ray {}, turned: {}",
                name,
                context.computeOnClient(client -> screen.stats().line()));
        context.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
    }

    private static void look(
            ClientGameTestContext context, XrayMineScreen screen, Vec3 middle, float yaw, float pitch, float far) {
        context.runOnClient(client -> screen.look(middle, yaw, pitch, far));
    }

    private void still(ClientGameTestContext context, XrayMineScreen screen, String name, String place) {
        context.waitTicks(3);
        screenshot(context, name + "-" + place);
        LOGGER.info(
                "x-ray {}, {}: {}",
                name,
                place,
                context.computeOnClient(client -> screen.stats().line()));
    }
}
