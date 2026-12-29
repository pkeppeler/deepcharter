package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerNotices;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerReadout;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerRegistry;

/**
 * Server entry point for the outpost feature, called from DeepCharter. Issues: #320, #1614 (the light tower).
 * Each part of the feature registers itself from here, one line per part.
 */
public final class OutpostInit {
    private OutpostInit() {}

    public static void init() {
        OutpostRegistry.register();
        OutpostSettling.init();
        IncidentReports.init();
        OutpostRiskNotices.init();
        OutpostNoise.init();
        BurstBreaks.init();
        LightTowerRegistry.register();
        LightTowerReadout.init();
        LightTowerNotices.init();
    }
}
