package io.github.pkeppeler.deepcharter.terminal;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * What a client needs to draw one online terminal, as the server sees it now. A dead terminal sends none: it refuses.
 *
 * @param type    the terminal type id
 * @param feature what the type adds ({@link TerminalFeatures}): present for a type that has one
 * @param notices the lines to show under the header ({@link TerminalNotices}): sent with the view, never saved
 * @param pods    the parked pods a pod terminal may serve and the one it serves ({@link PodPick});
 *                {@link PodChoice#NONE} for any other terminal
 * @param opens   whether it answers an opening, and so may open a page; an answer to a press only updates one
 * @param refusal why the press this view answers was refused; empty when it answers none, or one that was done
 */
public record TerminalView(
        BlockPos pos,
        Identifier type,
        Optional<TerminalFeature> feature,
        List<Component> notices,
        PodChoice pods,
        boolean opens,
        Optional<Component> refusal) {
    private static final StreamCodec<ByteBuf, List<Component>> NOTICES_CODEC =
            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.apply(ByteBufCodecs.list());

    /** What the view answers, in one byte; {@link #REFUSED} is followed by the line. */
    private static final int OPENED = 0;

    private static final int DONE = 1;
    private static final int REFUSED = 2;

    public static final StreamCodec<ByteBuf, TerminalView> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public TerminalView decode(ByteBuf buffer) {
            BlockPos pos = BlockPos.STREAM_CODEC.decode(buffer);
            Identifier type = Identifier.STREAM_CODEC.decode(buffer);
            TerminalView opened = new TerminalView(
                    pos,
                    type,
                    TerminalFeatures.codec(type).decode(buffer),
                    NOTICES_CODEC.decode(buffer),
                    PodChoice.STREAM_CODEC.decode(buffer));
            int answers = buffer.readByte();
            return switch (answers) {
                case OPENED -> opened;
                case DONE -> opened.answering();
                case REFUSED ->
                    opened.refusing(ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buffer));
                default -> throw new DecoderException("a terminal view answers nothing known: " + answers);
            };
        }

        @Override
        public void encode(ByteBuf buffer, TerminalView view) {
            BlockPos.STREAM_CODEC.encode(buffer, view.pos);
            Identifier.STREAM_CODEC.encode(buffer, view.type);
            TerminalFeatures.codec(view.type).encode(buffer, view.feature);
            NOTICES_CODEC.encode(buffer, view.notices);
            PodChoice.STREAM_CODEC.encode(buffer, view.pods);
            buffer.writeByte(view.opens ? OPENED : view.refusal.isPresent() ? REFUSED : DONE);
            view.refusal.ifPresent(
                    line -> ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buffer, line));
        }
    };

    public TerminalView {
        notices = List.copyOf(notices);
        if (opens && refusal.isPresent()) {
            throw new IllegalArgumentException("a refused press opens no page: " + refusal.get());
        }
    }

    /** The view that opens the terminal's page. */
    public TerminalView(
            BlockPos pos, Identifier type, Optional<TerminalFeature> feature, List<Component> notices, PodChoice pods) {
        this(pos, type, feature, notices, pods, true, Optional.empty());
    }

    /** This view as the answer to a press that was done. */
    TerminalView answering() {
        return new TerminalView(pos, type, feature, notices, pods, false, Optional.empty());
    }

    /** This view as the answer to a press refused with {@code line}. */
    public TerminalView refusing(Component line) {
        return new TerminalView(pos, type, feature, notices, pods, false, Optional.of(line));
    }

    /** The feature if the view carries one of class {@code kind}. */
    public <T extends TerminalFeature> Optional<T> feature(Class<T> kind) {
        return feature.filter(kind::isInstance).map(kind::cast);
    }
}
