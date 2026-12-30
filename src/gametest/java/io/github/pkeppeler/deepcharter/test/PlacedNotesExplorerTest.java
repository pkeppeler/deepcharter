package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.NoteCrews;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** How many of the placed Notes (#2760) a crew meets that walks in each hall ({@link NoteCrews}). */
public class PlacedNotesExplorerTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";

    @GameTest(
            environment = CampaignEnvironments.C,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + NoteCrews.TRIP_TICKS)
    public void aCrewThatExploresMeetsSome(GameTestHelper helper) {
        NoteCrews.send(helper, true, 1);
    }
}
