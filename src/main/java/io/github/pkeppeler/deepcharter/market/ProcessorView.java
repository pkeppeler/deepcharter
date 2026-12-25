package io.github.pkeppeler.deepcharter.market;

import io.github.pkeppeler.deepcharter.charter.SaleSplit;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the ore processor adds to its view: the charter's work orders, the ore in the cargo of the pods parked at it,
 * which the WITHDRAW ORE screen lists, and, while the Brickworks has power (#2206), where the slag brick is. The server
 * decides every action; this only tells the screen what to offer and what came of the last one.
 *
 * @param orders the work orders
 * @param cargo  the ore the readable pods the player may use hold between them, dearest ore first (#1445); an ore
 *               none holds is absent
 * @param bricks the slag brick in those pods' racks and in the player's pack, which MAKE SLAG BRICK changes (#1649);
 *               empty while the Brickworks is shut, and the screen then shows neither of its two services
 * @param sales  what the two sales would bring in now, and the split of the one just made (#2277)
 */
public record ProcessorView(WorkOrdersView orders, List<Hold> cargo, Optional<Bricks> bricks, Sales sales)
        implements TerminalFeature {
    public static final StreamCodec<ByteBuf, ProcessorView> STREAM_CODEC = StreamCodec.composite(
            WorkOrdersView.STREAM_CODEC,
            ProcessorView::orders,
            Hold.STREAM_CODEC.apply(ByteBufCodecs.list()),
            ProcessorView::cargo,
            ByteBufCodecs.optional(Bricks.STREAM_CODEC),
            ProcessorView::bricks,
            Sales.STREAM_CODEC,
            ProcessorView::sales,
            ProcessorView::new);

    /** How many of one ore the parked pods hold. */
    public record Hold(OreType ore, int count) {
        public static final StreamCodec<ByteBuf, Hold> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.map(ordinal -> OreType.values()[ordinal], OreType::ordinal),
                Hold::ore,
                ByteBufCodecs.VAR_INT,
                Hold::count,
                Hold::new);
    }

    /**
     * The slag brick the parked pods whose lining can be read hold in their racks, and the brick in the pack.
     *
     * @param racked   the bricks in their racks
     * @param rackSize what their racks take; 0 when no such pod is parked
     * @param over     the first of them that holds more than it takes, which the pod's own screen marks too
     * @param carried  the slag brick in the player's pack
     */
    public record Bricks(int racked, int rackSize, Optional<OverRack> over, int carried) {
        public static final StreamCodec<ByteBuf, Bricks> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Bricks::racked,
                ByteBufCodecs.VAR_INT,
                Bricks::rackSize,
                ByteBufCodecs.optional(OverRack.STREAM_CODEC),
                Bricks::over,
                ByteBufCodecs.VAR_INT,
                Bricks::carried,
                Bricks::new);
    }

    /**
     * A rack that holds more than it takes (#2311).
     *
     * @param serial its pod's serial, empty for a pod with none
     * @param racked the bricks in it
     * @param size   what it takes
     */
    public record OverRack(String serial, int racked, int size) {
        public static final StreamCodec<ByteBuf, OverRack> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                OverRack::serial,
                ByteBufCodecs.VAR_INT,
                OverRack::racked,
                ByteBufCodecs.VAR_INT,
                OverRack::size,
                OverRack::new);
    }

    /**
     * The money side of the screen. The screen divides {@code cargo} and {@code carried} with {@link SaleSplit}, which
     * is what the sale itself divides with, against the debt the client has now.
     *
     * @param cargo   what SELL ALL POD CARGO would bring in, in dollars
     * @param carried what SELL ALL CARRIED CARGO would bring in, in dollars
     * @param last    how the sale or work order reward this view answers was divided; empty when it answers none, or
     *                the charter owed nothing
     */
    public record Sales(long cargo, long carried, Optional<Last> last) {
        public Sales {
            if (cargo < 0 || carried < 0) {
                throw new IllegalArgumentException("sales of " + cargo + " and " + carried);
            }
        }

        /** The sale just made, or with {@code order} the work order reward just paid. */
        public record Last(SaleSplit split, boolean order) {}

        public static final Sales NONE = new Sales(0, 0, Optional.empty());

        private static final StreamCodec<ByteBuf, SaleSplit> SPLIT_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG,
                SaleSplit::amount,
                ByteBufCodecs.VAR_LONG,
                SaleSplit::toDebt,
                ByteBufCodecs.VAR_LONG,
                SaleSplit::stillOwed,
                SaleSplit::new);

        private static final StreamCodec<ByteBuf, Last> LAST_CODEC =
                StreamCodec.composite(SPLIT_CODEC, Last::split, ByteBufCodecs.BOOL, Last::order, Last::new);

        public static final StreamCodec<ByteBuf, Sales> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG,
                Sales::cargo,
                ByteBufCodecs.VAR_LONG,
                Sales::carried,
                ByteBufCodecs.optional(LAST_CODEC),
                Sales::last,
                Sales::new);
    }

    public ProcessorView {
        cargo = List.copyOf(cargo);
    }
}
