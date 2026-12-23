package io.github.pkeppeler.deepcharter.transmission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The lines that are over for one player, said or passed. Saved on the player and kept on death, so none comes twice.
 */
public record RadioState(Set<RadioLine> over) {
    public static final int VERSION = 1;
    public static final RadioState NONE = new RadioState(Set.of());

    private static final MapCodec<RadioState> BODY = RadioLine.CODEC
            .listOf()
            .fieldOf("over")
            .xmap(over -> new RadioState(Set.copyOf(over)), state -> List.copyOf(state.over()));
    public static final Codec<Versioned<RadioState>> CODEC = Versioned.codec(VERSION, BODY);

    public RadioState {
        over = Set.copyOf(over);
    }

    /** With {@code line} said, and the moments it passes over too. */
    public RadioState said(RadioLine line) {
        EnumSet<RadioLine> more = EnumSet.of(line);
        more.addAll(over);
        more.addAll(line.passes());
        return new RadioState(more);
    }
}
