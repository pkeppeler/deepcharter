package io.github.pkeppeler.deepcharter.test.support;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The still a night-vision fog test reads: the camera standing east-facing in layer 1's level. */
public final class NightVisionShots {
    private static final Logger LOGGER = LoggerFactory.getLogger(NightVisionShots.class);
    private static final float EAST = -90f;

    private NightVisionShots() {}

    /** The middle of the picture from {@code feet}, red, green and blue, logged under {@code name}. */
    public static int[] shot(
            ClientGameTestContext context, TestServerContext server, BlockPos feet, boolean nightVision, String name) {
        ShaftViews.nightVision(server, nightVision);
        stand(context, server, feet);
        context.waitTicks(5);
        ScreenBox box = ScreenBox.boxMedian(ClientChecks.skyShot(context, name));
        LOGGER.info("[night-vision-fog] {}: {}", name, box.medianHex());
        return new int[] {box.median(0), box.median(1), box.median(2)};
    }

    public static void stand(ClientGameTestContext context, TestServerContext server, BlockPos feet) {
        CavernSky.stand(
                context,
                server,
                s -> TestLayers.level(s, 1),
                feet,
                new CavernSky.View("night-vision-fog", 0, EAST, 0f));
    }
}
