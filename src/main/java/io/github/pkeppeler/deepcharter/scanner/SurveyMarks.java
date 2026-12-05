package io.github.pkeppeler.deepcharter.scanner;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * The finds one player's survey slips have marked (#1653): each shows as the find it is on that player's scanner, at
 * any tier, while its block is still a find. The state is the player attachment {@link ScannerRegistry#SURVEY_MARKS},
 * kept on death and sent to its owner only. A mark whose find is dug is dropped the next time a slip is read, if the
 * find's chunk is loaded in the reader's level; a mark in another level or an unloaded chunk waits for a read there.
 */
public record SurveyMarks(List<GlobalPos> marks) {
    public static final int VERSION = 1;
    public static final SurveyMarks DEFAULT = new SurveyMarks(List.of());
    /** The most marks a player keeps; a slip read with this many is refused and kept. */
    public static final int MAX = 16;

    private static final MapCodec<SurveyMarks> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    GlobalPos.CODEC.sizeLimitedListOf(MAX).fieldOf("marks").forGetter(SurveyMarks::marks))
            .apply(instance, SurveyMarks::new));
    public static final StreamCodec<ByteBuf, SurveyMarks> STREAM =
            GlobalPos.STREAM_CODEC.apply(ByteBufCodecs.list(MAX)).map(SurveyMarks::new, SurveyMarks::marks);
    /**
     * The disk codec of the attachment, which never fails to decode: more than {@link #MAX} marks read as unreadable.
     * The wire refuses more than {@link #MAX} too.
     */
    public static final Codec<Versioned<SurveyMarks>> CODEC = Versioned.codec(VERSION, BODY);

    public SurveyMarks {
        if (marks.size() > MAX) {
            throw new IllegalArgumentException("at most " + MAX + " survey marks, got " + marks.size());
        }
        marks = List.copyOf(marks);
    }

    /** Whether no slip can add a mark until one is dug. */
    boolean full() {
        return marks.size() >= MAX;
    }

    /** {@code mark} added at the end; the caller has checked {@link #full}. */
    SurveyMarks with(GlobalPos mark) {
        List<GlobalPos> next = new ArrayList<>(marks);
        next.add(mark);
        return new SurveyMarks(next);
    }

    /** The marked positions in {@code dimension}, as {@link net.minecraft.core.BlockPos#asLong} values. */
    public Set<Long> in(ResourceKey<Level> dimension) {
        return marks.stream()
                .filter(mark -> mark.dimension().equals(dimension))
                .map(mark -> mark.pos().asLong())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The marks of {@code player} in its level, or none when they cannot be read. Never throws. */
    public static Set<Long> of(Player player) {
        return Versioned.readable(player, ScannerRegistry.SURVEY_MARKS)
                .map(marks -> marks.in(player.level().dimension()))
                .orElse(Set.of());
    }
}
