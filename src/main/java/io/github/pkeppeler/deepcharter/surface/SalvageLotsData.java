package io.github.pkeppeler.deepcharter.surface;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The salvage lots of #1945 ({@link SalvageLots}): who has had theirs, and the patches of crates not yet set down
 * because their ground was not loaded. Saved, so a lot granted to a player is never granted twice and a patch survives
 * a restart.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and
 * every use of it throws, so a newer world is never overwritten by an older build (ADR 0007). The tick and join paths
 * read it through {@link #readable} and skip it.
 */
public final class SalvageLotsData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "salvage_lots");

    /**
     * Crates still to set down round a point of the yard.
     *
     * @param owner   the player whose lot it is: told if it is given up
     * @param level   the level it is set down in, the overworld in a game
     * @param x       the patch's centre, east
     * @param z       the patch's centre, south
     * @param crates  how many crates it still owes
     * @param rerolls how many times it has moved to a new centre, because its ground took none or not all of them
     */
    public record Patch(UUID owner, Identifier level, int x, int z, int crates, int rerolls) {
        static final Codec<Patch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("owner").forGetter(Patch::owner),
                        Identifier.CODEC.fieldOf("level").forGetter(Patch::level),
                        Codec.INT.fieldOf("x").forGetter(Patch::x),
                        Codec.INT.fieldOf("z").forGetter(Patch::z),
                        Codec.intRange(1, Integer.MAX_VALUE).fieldOf("crates").forGetter(Patch::crates),
                        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("rerolls").forGetter(Patch::rerolls))
                .apply(instance, Patch::new));
    }

    private record Body(List<UUID> granted, List<Patch> pending) {
        static final Codec<Body> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.listOf().fieldOf("granted").forGetter(Body::granted),
                        Patch.CODEC.listOf().fieldOf("pending").forGetter(Body::pending))
                .apply(instance, Body::new));
    }

    private record State(Set<UUID> granted, List<Patch> pending) {}

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC.fieldOf("lots"));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<SalvageLotsData> CODEC =
            VERSIONED_CODEC.xmap(SalvageLotsData::new, SalvageLotsData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<SalvageLotsData> TYPE =
            new SavedDataType<>(ID, SalvageLotsData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<State> state;

    public SalvageLotsData() {
        this.state = SavedState.fresh(ID, VERSION, new State(new LinkedHashSet<>(), new ArrayList<>()));
    }

    private SalvageLotsData(Versioned<Body> loaded) {
        this.state = SavedState.load(
                ID,
                VERSION,
                loaded,
                body -> new State(new LinkedHashSet<>(body.granted()), new ArrayList<>(body.pending())));
    }

    private Versioned<Body> versioned() {
        return state.versioned(held -> new Body(List.copyOf(held.granted()), List.copyOf(held.pending())));
    }

    /**
     * The world's lots if readable; otherwise empty, after logging that once. Never throws. Call on the server thread.
     */
    public static Optional<SalvageLotsData> readable(MinecraftServer server) {
        SalvageLotsData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    /** Records {@code player}'s lot and queues its patches. False, changing nothing, when they already had one. */
    public boolean grant(UUID player, List<Patch> patches) {
        State held = state.orThrow();
        if (!held.granted().add(player)) {
            return false;
        }
        held.pending().addAll(patches);
        setDirty();
        return true;
    }

    /** The patches still owed, as a copy that later changes do not touch. */
    public List<Patch> pending() {
        return List.copyOf(state.orThrow().pending());
    }

    /** Settles {@code patch}: removes it and queues {@code rest}, the crates it could not set down, if any. */
    void settle(Patch patch, Optional<Patch> rest) {
        List<Patch> pending = state.orThrow().pending();
        if (pending.remove(patch)) {
            rest.ifPresent(pending::add);
            setDirty();
        }
    }
}
