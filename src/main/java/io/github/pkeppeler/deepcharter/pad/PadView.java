package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a fuel pump's or the Hoist House's view says about the pads.
 *
 * @param awake        whether the Hoist House runs them
 * @param destinations where the viewer can go from here, priced for how they stand now (on foot, or in their pod)
 */
public record PadView(boolean awake, List<Destination> destinations) implements TerminalFeature {
    /**
     * One place to go.
     *
     * @param town  true for Prosperity, which has no layer or owner
     * @param layer the outpost's layer, 0 for the town
     * @param owner the charter whose plate it is
     * @param name  that charter's name when it is not the viewer's own, empty otherwise
     * @param fare  dollars of power for the trip
     */
    public record Destination(boolean town, int layer, UUID owner, String name, long fare) {
        private static final StreamCodec<ByteBuf, Destination> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Destination::town,
                ByteBufCodecs.VAR_INT,
                Destination::layer,
                UUIDUtil.STREAM_CODEC,
                Destination::owner,
                ByteBufCodecs.STRING_UTF8,
                Destination::name,
                ByteBufCodecs.VAR_LONG,
                Destination::fare,
                Destination::new);
    }

    public static final StreamCodec<ByteBuf, PadView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            PadView::awake,
            Destination.STREAM_CODEC.apply(ByteBufCodecs.list()),
            PadView::destinations,
            PadView::new);

    public PadView {
        destinations = List.copyOf(destinations);
    }
}
