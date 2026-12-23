package io.github.pkeppeler.deepcharter.records;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** The records board as its screen shows it. An empty count is one whose saved data this build cannot read. */
public record RecordsView(List<Entry> entries) implements TerminalFeature {

    /**
     * One charter's line on the board.
     *
     * @param deepest      blocks below the surface, shown as metres
     * @param late         true for a charter older than the counting: its pay and salvage leave out what came before
     * @param own          true for the reader's own charter
     */
    public record Entry(
            String name,
            boolean dormant,
            int deepest,
            Optional<Long> hauled,
            Optional<Integer> salvaged,
            Optional<Integer> orders,
            Optional<Integer> outposts,
            boolean late,
            boolean own) {
        private static final StreamCodec<ByteBuf, Optional<Long>> LONG = ByteBufCodecs.optional(ByteBufCodecs.VAR_LONG);
        private static final StreamCodec<ByteBuf, Optional<Integer>> INT =
                ByteBufCodecs.optional(ByteBufCodecs.VAR_INT);

        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Entry::name,
                ByteBufCodecs.BOOL,
                Entry::dormant,
                ByteBufCodecs.VAR_INT,
                Entry::deepest,
                LONG,
                Entry::hauled,
                INT,
                Entry::salvaged,
                INT,
                Entry::orders,
                INT,
                Entry::outposts,
                ByteBufCodecs.BOOL,
                Entry::late,
                ByteBufCodecs.BOOL,
                Entry::own,
                Entry::new);
    }

    public static final StreamCodec<ByteBuf, RecordsView> STREAM_CODEC =
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()).map(RecordsView::new, RecordsView::entries);

    public RecordsView {
        entries = List.copyOf(entries);
    }
}
