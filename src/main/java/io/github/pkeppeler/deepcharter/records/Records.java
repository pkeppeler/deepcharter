package io.github.pkeppeler.deepcharter.records;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrderData;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/**
 * What the records board shows, and the two counts the board has to keep itself (SPEC section 4). Server thread only.
 * Counting never throws: with unreadable records nothing is counted, so a sale or a salvage still goes through.
 */
public final class Records {
    private Records() {}

    static void begin(MinecraftServer server) {
        RecordsData data = RecordsData.get(server);
        if (data.isReadable() && Charters.isReadable(server)) {
            data.begin(Charters.allOrThrow(server).stream().map(Charter::id).toList());
        }
    }

    /** The ore processor paid the charter {@code dollars} for ore it handed over. */
    public static void hauled(MinecraftServer server, CharterId charter, long dollars) {
        count(server, charter, dollars, 0);
    }

    /** The charter brought a wreck home: the hangar restored it or scrapped it. */
    public static void salvaged(MinecraftServer server, CharterId charter) {
        count(server, charter, 0, 1);
    }

    private static void count(MinecraftServer server, CharterId charter, long hauled, int salvaged) {
        RecordsData data = RecordsData.get(server);
        if (data.isReadable()) {
            data.add(charter, hauled, salvaged);
        }
    }

    /** One entry per charter, in the order they were founded: the board ranks nobody. Charter data must be readable. */
    public static RecordsView view(MinecraftServer server, Optional<CharterId> reader) {
        return new RecordsView(Charters.allOrThrow(server).stream()
                .map(charter -> entry(server, charter, reader.equals(Optional.of(charter.id()))))
                .toList());
    }

    private static RecordsView.Entry entry(MinecraftServer server, Charter charter, boolean own) {
        RecordsData records = RecordsData.get(server);
        Optional<RecordsData.Tally> tally =
                records.isReadable() ? Optional.of(records.tally(charter.id())) : Optional.empty();
        return new RecordsView.Entry(
                charter.name(),
                charter.dormant(),
                charter.deepestPoint(),
                tally.map(RecordsData.Tally::hauled),
                tally.map(RecordsData.Tally::salvaged),
                ordersFilled(server, charter.id()),
                outposts(server, charter.id()),
                records.isReadable() && records.countsLate(charter.id()),
                own);
    }

    /** Every round of a repeatable order and every finished one-shot, all of which the orders have always saved. */
    private static Optional<Integer> ordersFilled(MinecraftServer server, CharterId charter) {
        WorkOrderData data = WorkOrderData.get(server);
        if (!data.isReadable()) {
            return Optional.empty();
        }
        return Optional.of(Arrays.stream(WorkOrder.values())
                .map(order ->
                        new WorkOrdersView.Entry(order, data.delivered(charter, order), data.rounds(charter, order)))
                .mapToInt(entry -> entry.rounds() + (entry.done() ? 1 : 0))
                .sum());
    }

    private static Optional<Integer> outposts(MinecraftServer server, CharterId charter) {
        OutpostData data = OutpostData.get(server);
        if (!data.isReadable()) {
            return Optional.empty();
        }
        return Optional.of((int) data.all().stream()
                .filter(outpost -> outpost.charter().equals(charter))
                .count());
    }
}
