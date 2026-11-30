package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the hangar console's screen needs beyond the generic terminal view: the state of the viewing player's one Mole.
 * It rides on the view as the terminal's {@link TerminalFeature}.
 *
 * @param mole              the state of the viewing player's Mole, {@link MoleState#NONE} when they have none or the
 * records cannot be read
 * @param armedTicksLeft    the ticks left of the player's first press on Write Off, which the second must come within;
 * 0
 *                          unless {@code mole} is {@link MoleState#WRECKED}
 * @param writeOffTicksLeft the game ticks until a filed write-off takes effect: 0 unless {@code mole} is {@link
 * MoleState#WRITING_OFF}
 * @param coatFree          whether the pod the console serves takes its free first coat (#1601): a working pod of the
 *                          player's charter that no pilot has painted yet; false with no such pod, so the screen then
 *                          shows the repaint price
 */
public record HangarView(MoleState mole, int writeOffTicksLeft, int armedTicksLeft, boolean coatFree)
        implements TerminalFeature {
    /** Where a player's one Mole stands, for the screen's status line. */
    public enum MoleState {
        NONE,
        WORKING,
        WRECKED,
        WRITING_OFF
    }

    public static final StreamCodec<ByteBuf, HangarView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(ordinal -> MoleState.values()[ordinal], MoleState::ordinal),
            HangarView::mole,
            ByteBufCodecs.VAR_INT,
            HangarView::writeOffTicksLeft,
            ByteBufCodecs.VAR_INT,
            HangarView::armedTicksLeft,
            ByteBufCodecs.BOOL,
            HangarView::coatFree,
            HangarView::new);

    public HangarView {
        if (writeOffTicksLeft < 0 || (writeOffTicksLeft > 0 && mole != MoleState.WRITING_OFF)) {
            throw new IllegalArgumentException(
                    "a Mole that is " + mole + " cannot have " + writeOffTicksLeft + " ticks of write-off left");
        }
        if (armedTicksLeft < 0 || (armedTicksLeft > 0 && mole != MoleState.WRECKED)) {
            throw new IllegalArgumentException(
                    "a Mole that is " + mole + " cannot have a write-off armed for " + armedTicksLeft + " ticks");
        }
    }
}
