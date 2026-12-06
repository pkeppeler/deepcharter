package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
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
 * @param paint             what the paint shop offers the pod the console serves (#1601): a price, or why it takes none
 * @param crewmates         the viewer's online crewmates who hold no Mole place, whom the viewer may assemble a Mole
 *                          for (#1951), the Director first; one with a Mole, a wreck or a filed write-off is left out
 */
public record HangarView(
        MoleState mole, int writeOffTicksLeft, int armedTicksLeft, PaintOffer paint, List<Crewmate> crewmates)
        implements TerminalFeature {
    /** A crewmate the viewer may assemble a Mole for: who, and the name the console shows. */
    public record Crewmate(UUID id, String name) {
        public static final StreamCodec<ByteBuf, Crewmate> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Crewmate::id, ByteBufCodecs.STRING_UTF8, Crewmate::name, Crewmate::new);
    }

    /**
     * The view of a player with no Mole and no crewmate to build for: shown when the records cannot be read, the viewer
     * has no charter, or before the server's first view arrives.
     */
    public static HangarView noMole(PaintOffer paint) {
        return new HangarView(MoleState.NONE, 0, 0, paint, List.of());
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
            // values()[ordinal] throws on a place no offer has: the wire refuses it, as the paint codecs do.
            ByteBufCodecs.idMapper(ordinal -> PaintOffer.values()[ordinal], PaintOffer::ordinal),
            HangarView::paint,
            Crewmate.STREAM_CODEC.apply(ByteBufCodecs.list()),
            HangarView::crewmates,
            HangarView::new);

    public HangarView {
        crewmates = List.copyOf(crewmates);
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
