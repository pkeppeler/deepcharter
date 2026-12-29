package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

/** MOLE-0117 as a place that a crew looks for (#2760): from Hal's last message in Black Water until it has his log. */
public final class HalsMole {
    /** T27, in which he says that he left his lamp on his pod. */
    private static final Identifier LAST_MESSAGE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t27");

    private HalsMole() {}

    /**
     * Where MOLE-0117 lies for {@code charter} while it looks for it. Empty before that message and once the log is
     * filed, while none is set in {@code level}, and while a record cannot be read. Loads nothing.
     */
    public static Optional<BlockPos> soughtBy(ServerLevel level, CharterId charter) {
        TransmissionData messages = TransmissionData.get(level.getServer());
        if (!messages.isReadable()
                || !messages.progress(charter).fired().contains(LAST_MESSAGE)
                || Notes.hasFound(level.getServer(), charter, PlacedNote.MOLE.id())) {
            return Optional.empty();
        }
        return PlacedNotesData.readable(level.getServer())
                .flatMap(data -> data.place(charter, PlacedNote.MOLE))
                .map(place -> place.sheet().at())
                .filter(at -> at.dimension().equals(level.dimension()))
                .map(at -> at.pos());
    }
}
