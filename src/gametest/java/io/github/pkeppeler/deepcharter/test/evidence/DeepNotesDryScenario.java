package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Evidence scenario "deep-notes-dry" for #2760: the Notes of the Hollows and the Lattice. */
public class DeepNotesDryScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "deep-notes-dry";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new PlacedNotesScenes(this)
                .show(context, List.of(PlacedNote.MEMO, PlacedNote.SPORES, PlacedNote.HALLS, PlacedNote.PRINTOUT));
    }
}
