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
 * @param answer  what the view was sent for
 */
public record TerminalView(
        BlockPos pos,
        Identifier type,
        Optional<TerminalFeature> feature,
        List<Component> notices,
        PodChoice pods,
        Answer answer) {
    /** What a view answers. */
    public sealed interface Answer {
        /** The player opened the terminal: the only answer that may open its page. */
        record Opened() implements Answer {}

        /** A press that was done, and what the page says of it, where the page would not show it otherwise (#2534). */
        record Done(Optional<Said> said) implements Answer {}

        /** A press that was refused, and why. */
        record Refused(Component line) implements Answer {}
    }

    /**
     * What a press that was done says (#2534), in three lengths. The page says the first of {@code page} and {@code
     * shortPage} that fits its two rows, and else {@code bar}, which holds one line: it is also what the action bar
     * gets for a page that was closed before the answer came.
     */
    public record Said(Component page, Component shortPage, Component bar) {}

    private static final StreamCodec<ByteBuf, List<Component>> NOTICES_CODEC =
            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.apply(ByteBufCodecs.list());

    /**
     * The byte that says which {@link Answer} it is; {@link #REFUSED} is followed by the line, and {@link #SAID}, a
     * press that was done, by its three lines.
     */
    private static final int OPENED = 0;

    private static final int DONE = 1;
    private static final int REFUSED = 2;
    private static final int SAID = 3;

    public static final StreamCodec<ByteBuf, TerminalView> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public TerminalView decode(ByteBuf buffer) {
            BlockPos pos = BlockPos.STREAM_CODEC.decode(buffer);
            Identifier type = Identifier.STREAM_CODEC.decode(buffer);
            return new TerminalView(
                    pos,
                    type,
                    TerminalFeatures.codec(type).decode(buffer),
                    NOTICES_CODEC.decode(buffer),
                    PodChoice.STREAM_CODEC.decode(buffer),
                    decodeAnswer(buffer));
        }

        private static Answer decodeAnswer(ByteBuf buffer) {
            int answer = buffer.readByte();
            return switch (answer) {
                case OPENED -> new Answer.Opened();
                case DONE -> new Answer.Done(Optional.empty());
                case REFUSED ->
                    new Answer.Refused(ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buffer));
                case SAID ->
                    new Answer.Done(Optional.of(new Said(
                            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buffer),
                            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buffer),
                            ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buffer))));
                default -> throw new DecoderException("a terminal view answers nothing known: " + answer);
            };
        }

        @Override
        public void encode(ByteBuf buffer, TerminalView view) {
            BlockPos.STREAM_CODEC.encode(buffer, view.pos);
            Identifier.STREAM_CODEC.encode(buffer, view.type);
            TerminalFeatures.codec(view.type).encode(buffer, view.feature);
            NOTICES_CODEC.encode(buffer, view.notices);
            PodChoice.STREAM_CODEC.encode(buffer, view.pods);
            switch (view.answer) {
                case Answer.Opened _ -> buffer.writeByte(OPENED);
                case Answer.Done(Optional<Said> said) -> {
                    buffer.writeByte(said.isPresent() ? SAID : DONE);
                    said.ifPresent(lines -> {
                        ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buffer, lines.page());
                        ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buffer, lines.shortPage());
                        ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buffer, lines.bar());
                    });
                }
                case Answer.Refused(Component line) -> {
                    buffer.writeByte(REFUSED);
                    ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buffer, line);
                }
            }
        }
    };

    public TerminalView {
        notices = List.copyOf(notices);
    }

    /** The view that opens the terminal's page. */
    public TerminalView(
            BlockPos pos, Identifier type, Optional<TerminalFeature> feature, List<Component> notices, PodChoice pods) {
        this(pos, type, feature, notices, pods, new Answer.Opened());
    }

    /** This view as the answer to a press that was done. */
    TerminalView answering(Optional<Said> said) {
        return new TerminalView(pos, type, feature, notices, pods, new Answer.Done(said));
    }

    /** This view as the answer to a press that was done and says {@code said}. */
    // test-seam: the layout test answers every page with a done line, as a server would
    public TerminalView answeringWith(Said said) {
        return answering(Optional.of(said));
    }

    /**
     * This view for a page other than the one that was pressed: without what a done press said. A refusal stays, since
     * that page covers the action bar.
     */
    public TerminalView silenced() {
        return answer instanceof Answer.Refused ? this : answering(Optional.empty());
    }

    /** This view as the answer to a press refused with {@code line}. */
    public TerminalView refusing(Component line) {
        return new TerminalView(pos, type, feature, notices, pods, new Answer.Refused(line));
    }

    /** Whether the view may open the terminal's page; the answer to a press only updates one. */
    public boolean opens() {
        return answer instanceof Answer.Opened;
    }

    /** Why the press this view answers was refused; empty when it answers none, or one that was done. */
    public Optional<Component> refusal() {
        return answer instanceof Answer.Refused(Component line) ? Optional.of(line) : Optional.empty();
    }

    /** What the press this view answers says it did; empty when it answers none, or one that says nothing. */
    public Optional<Said> said() {
        return answer instanceof Answer.Done(Optional<Said> said) ? said : Optional.empty();
    }

    /** The feature if the view carries one of class {@code kind}. */
    public <T extends TerminalFeature> Optional<T> feature(Class<T> kind) {
        return feature.filter(kind::isInstance).map(kind::cast);
    }
}
