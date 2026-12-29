package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Evidence scenario "deep-notes-wet" for #2760: the Notes of the Drowned Deep, MOLE-0117's log among them. */
public class DeepNotesWetScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "deep-notes-wet";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new PlacedNotesScenes(this).show(context, List.of(PlacedNote.HYMN, PlacedNote.MOLE, PlacedNote.BASIN));
    }
}
