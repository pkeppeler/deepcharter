package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the hangar console's screen needs beyond the generic terminal view: the state of the viewing player's one Mole.
 * It rides on the view as the terminal's {@link TerminalFeature}.
 *
 * @param mole              the state of the viewing player's Mole, {@link MoleState#NONE} when they have none, can buy
 *                          one, or the records cannot be read
 * @param armedTicksLeft    the ticks left of the player's first press on Write Off, which the second must come within;
 * 0
 *                          unless {@code mole} is {@link MoleState#WRECKED}
 * @param writeOffTicksLeft the game ticks until a filed write-off takes effect: 0 unless {@code mole} is {@link
 * MoleState#WRITING_OFF}
 * @param paint             what the paint shop offers the pod the console serves (#1601): a price, or why it takes none
 */
public record HangarView(MoleState mole, int writeOffTicksLeft, int armedTicksLeft, PaintOffer paint)
        implements TerminalFeature {
    /**
     * The view of a player with no Mole: shown when the records cannot be read, the viewer has no charter, or before
     * the server's first view arrives.
     */
    public static HangarView noMole(PaintOffer paint) {
        return new HangarView(MoleState.NONE, 0, 0, paint);
    }

    /** What a pick at the paint shop would do to the served pod, so the screen shows a price only where one applies. */
    public enum PaintOffer {
        /** No pod the player may use is parked at the console. */
        NO_POD,
        /** The pod has no registration: it wears no paint. */
        UNREGISTERED,
        /** The pod is a wreck: restore it first. */
        WRECK,
        /** The pod's coat is from another version of the mod. */
        UNREADABLE,
        /** The pod's first pick, free. */
        FREE,
        /** A repaint, at {@code HangarTuning#repaintPrice}. */
        REPAINT
    }

    /** Where a player's one Mole stands, for the screen's status line. */
    public enum MoleState {
        /** None, and none owed: the console sells one. */
        NONE,
        /** A free one is due and not yet in the bay. */
        DUE,
        /** A replacement is owed on another charter, which paid for the write-off. */
        OWED_ELSEWHERE,
        /** Their Mole belongs to a charter they are not on. */
        ELSEWHERE,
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
            // values()[ordinal] throws on a place no offer has: the wire refuses it, as the paint codecs do.
            ByteBufCodecs.idMapper(ordinal -> PaintOffer.values()[ordinal], PaintOffer::ordinal),
            HangarView::paint,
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
