package io.github.pkeppeler.deepcharter.charter.terminal;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What one contract terminal adds to its view for one player.
 *
 * @param road true at the Haul Road's head for a crew member who has no Mole yet: the screen says where theirs waits
 *             and offers to report straight to town
 */
public record ContractView(boolean road) implements TerminalFeature {
    public static final StreamCodec<ByteBuf, ContractView> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(ContractView::new, ContractView::road);
}
