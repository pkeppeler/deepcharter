package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a fuel pump's or the Hoist House's view says about the pads.
 *
 * @param awake        whether the Hoist House runs them
 * @param departing    the viewer's count is running, so the page closes itself
 * @param destinations where the viewer can go from here, priced for how they stand now (on foot, or in their pod)
 * @param blocked      the end of a {@code message.deepcharter.pad} key that says why they cannot go anywhere as they are
 * @param pod          the serial of the pod that goes with them, empty on foot
 * @param aboard       the people who would ride with them
 * @param desk         the end of a {@code message.deepcharter.pad.desk} key that says why the desk sells them no plate
 */
public record PadView(
        boolean awake,
        boolean departing,
        List<Destination> destinations,
        Optional<String> blocked,
        String pod,
        int aboard,
        Optional<String> desk)
        implements TerminalFeature {
    /**
     * One place to go.
     *
     * @param town   true for Prosperity, which has no layer or owner
     * @param layer  the outpost's layer, 0 for the town
     * @param owner  the charter whose plate it is
     * @param name   that charter's name when it is not the viewer's own, empty otherwise
     * @param fare   dollars of power for the trip
     * @param tooDear the account is short of it and this trip takes no debt
     */
    public record Destination(boolean town, int layer, UUID owner, String name, long fare, boolean tooDear) {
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
                ByteBufCodecs.BOOL,
                Destination::tooDear,
                Destination::new);
    }

    public static final StreamCodec<ByteBuf, PadView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            PadView::awake,
            ByteBufCodecs.BOOL,
            PadView::departing,
            Destination.STREAM_CODEC.apply(ByteBufCodecs.list()),
            PadView::destinations,
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
            PadView::blocked,
            ByteBufCodecs.STRING_UTF8,
            PadView::pod,
            ByteBufCodecs.VAR_INT,
            PadView::aboard,
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
            PadView::desk,
            PadView::new);

    public PadView {
        destinations = List.copyOf(destinations);
    }
}
