package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the repair station's screen needs beyond the generic view.
 *
 * @param storeShut whether the Pay Office still waits for its fuse, which the row that points at the Store says
 */
public record RepairView(boolean storeShut) implements TerminalFeature {
    public static final StreamCodec<ByteBuf, RepairView> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(RepairView::new, RepairView::storeShut);
}
