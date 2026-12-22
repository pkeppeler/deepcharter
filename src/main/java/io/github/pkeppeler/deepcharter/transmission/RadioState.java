package io.github.pkeppeler.deepcharter.transmission;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;

/**
 * What one player has had from Hal: their first pod, whose radio he is on, and the lines that are over, said or
 * passed. Saved on the player and kept on death, so no line comes twice.
 */
public record RadioState(Optional<UUID> pod, Set<RadioLine> over) {
    public static final int VERSION = 1;
    public static final RadioState NONE = new RadioState(Optional.empty(), Set.of());

    private static final MapCodec<RadioState> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    UUIDUtil.STRING_CODEC.optionalFieldOf("pod").forGetter(RadioState::pod),
                    RadioLine.CODEC.listOf().fieldOf("over").forGetter(state -> List.copyOf(state.over())))
            .apply(instance, (pod, over) -> new RadioState(pod, Set.copyOf(over))));
    public static final Codec<Versioned<RadioState>> CODEC = Versioned.codec(VERSION, BODY);

    public RadioState {
        over = Set.copyOf(over);
    }

    public RadioState on(UUID firstPod) {
        return new RadioState(Optional.of(firstPod), over);
    }

    /** With {@code line} said, and the moments it passes over too. */
    public RadioState said(RadioLine line) {
        EnumSet<RadioLine> more = EnumSet.of(line);
        more.addAll(over);
        more.addAll(line.passes());
        return new RadioState(pod, more);
    }
}
