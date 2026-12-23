package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.hangar.TowJobSite;
import java.util.Optional;
import net.fabricmc.api.ModInitializer;
import net.minecraft.server.level.ServerLevel;

/**
 * Where the first tow's shafts go in the GameTest server's world, which keeps layer 1 as a dimension of its own: under
 * the colony's columns there, with the yard's ground {@value #GROUND_UNDER_TOP} rows under the layer's top. A test
 * builds that ground before it takes the job.
 */
public final class TowJobStandIn implements ModInitializer {
    public static final int GROUND_UNDER_TOP = 20;

    @Override
    public void onInitialize() {
        TowJobSite.standIn(server -> {
            ServerLevel level = TestLayers.level(server, 1);
            int top = TestLayers.band(level, 1).maxY();
            return Optional.of(new TowJobSite.Ground(level, top, top - GROUND_UNDER_TOP));
        });
    }
}
