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
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.of(Entry::encode, Entry::decode);

        private static final StreamCodec<ByteBuf, Optional<Long>> LONG = ByteBufCodecs.optional(ByteBufCodecs.VAR_LONG);
        private static final StreamCodec<ByteBuf, Optional<Integer>> INT =
                ByteBufCodecs.optional(ByteBufCodecs.VAR_INT);

        private static void encode(ByteBuf buffer, Entry entry) {
            ByteBufCodecs.STRING_UTF8.encode(buffer, entry.name);
            ByteBufCodecs.BOOL.encode(buffer, entry.dormant);
            ByteBufCodecs.VAR_INT.encode(buffer, entry.deepest);
            LONG.encode(buffer, entry.hauled);
            INT.encode(buffer, entry.salvaged);
            INT.encode(buffer, entry.orders);
            INT.encode(buffer, entry.outposts);
            ByteBufCodecs.BOOL.encode(buffer, entry.late);
            ByteBufCodecs.BOOL.encode(buffer, entry.own);
        }

        private static Entry decode(ByteBuf buffer) {
            return new Entry(
                    ByteBufCodecs.STRING_UTF8.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    LONG.decode(buffer),
                    INT.decode(buffer),
                    INT.decode(buffer),
                    INT.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer));
        }
    }

    public static final StreamCodec<ByteBuf, RecordsView> STREAM_CODEC =
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()).map(RecordsView::new, RecordsView::entries);

    public RecordsView {
        entries = List.copyOf(entries);
    }
}
