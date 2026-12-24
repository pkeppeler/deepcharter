package io.github.pkeppeler.deepcharter.rampup;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The opening times of every player who has joined, saved with the world so that the command can list those who are
 * offline.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable and is written back
 * unchanged (ADR 0007).
 */
public final class RampUpData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ramp_up");
    private static final Codec<Versioned<List<Entry>>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Entry.CODEC.listOf().fieldOf("players"));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<RampUpData> CODEC = VERSIONED_CODEC.xmap(RampUpData::new, RampUpData::versioned);

    public static final SavedDataType<RampUpData> TYPE =
            new SavedDataType<>(ID, RampUpData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    /**
     * One player.
     *
     * @param name     the name they last joined with
     * @param measured false for a player who had already played in this world when they were first seen, who may have
     *                 taken steps nobody timed, and for everyone in a world started late: none of theirs is ever timed
     * @param played   their play time when they were last seen, in ticks
     * @param marks    the play time, in ticks, at which each mark was first reached
     */
    public record Entry(UUID player, String name, boolean measured, long played, Map<RampUpMark, Long> marks) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("player").forGetter(Entry::player),
                        Codec.STRING.fieldOf("name").forGetter(Entry::name),
                        Codec.BOOL.fieldOf("measured").forGetter(Entry::measured),
                        Codec.LONG.fieldOf("played").forGetter(Entry::played),
                        Codec.unboundedMap(RampUpMark.CODEC, Codec.LONG)
                                .fieldOf("marks")
                                .forGetter(Entry::marks))
                .apply(instance, Entry::new));

        public Entry {
            marks = Map.copyOf(marks);
        }

        Entry seenAs(String newName, long newPlayed) {
            return new Entry(player, newName, measured, newPlayed, marks);
        }

        /** With nothing timed, now or later. */
        Entry unmeasured() {
            return new Entry(player, name, false, played, Map.of());
        }

        /** With {@code mark} reached at this row's play time. */
        Entry withMark(RampUpMark mark) {
            Map<RampUpMark, Long> more = new HashMap<>(marks);
            more.put(mark, played);
            return new Entry(player, name, measured, played, more);
        }
    }

    private final SavedState<Map<UUID, Entry>> state;

    public RampUpData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private RampUpData(Versioned<List<Entry>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, entries -> {
            Map<UUID, Entry> players = new LinkedHashMap<>();
            entries.forEach(entry -> players.put(entry.player(), entry));
            return players;
        });
    }

    /** The world's times. Call on the server thread. */
    public static RampUpData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /**
     * False (logged once) when the saved data is of a version this build cannot read: every other method then throws.
     */
    public boolean isReadable() {
        return state.isReadable();
    }

    public Optional<Entry> entry(UUID player) {
        return Optional.ofNullable(state.orThrow().get(player));
    }

    /** Every player, in the order they were first seen. */
    public List<Entry> entries() {
        return List.copyOf(state.orThrow().values());
    }

    public void put(Entry entry) {
        if (!entry.equals(state.orThrow().put(entry.player(), entry))) {
            setDirty();
        }
    }

    private Versioned<List<Entry>> versioned() {
        return state.versioned(players -> List.copyOf(players.values()));
    }
}
