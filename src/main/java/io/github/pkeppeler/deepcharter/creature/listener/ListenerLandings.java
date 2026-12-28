package io.github.pkeppeler.deepcharter.creature.listener;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/**
 * Where crews have come through the crust into the Lattice (#928): no Listener stands near one, so that a crew's way
 * in stays theirs. Saved with the world, one place for all that came down beside each other. Data of another version
 * loads as unreadable and is written back unchanged.
 */
public final class ListenerLandings extends SavedData {
    public static final int VERSION = 1;
    /** Two crews that came down this near each other came down at one place. */
    private static final double ONE_LANDING = 16;

    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener_landings");
    private static final MapCodec<List<GlobalPos>> BODY =
            GlobalPos.CODEC.listOf().fieldOf("landings");
    private static final Codec<Versioned<List<GlobalPos>>> VERSIONED_CODEC = Versioned.codec(VERSION, BODY);
    public static final Codec<ListenerLandings> CODEC =
            VERSIONED_CODEC.xmap(ListenerLandings::new, ListenerLandings::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<ListenerLandings> TYPE =
            new SavedDataType<>(ID, ListenerLandings::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<List<GlobalPos>> state;

    public ListenerLandings() {
        this.state = SavedState.fresh(ID, VERSION, new ArrayList<>());
    }

    private ListenerLandings(Versioned<List<GlobalPos>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, ArrayList::new);
    }

    private Versioned<List<GlobalPos>> versioned() {
        return state.versioned(List::copyOf);
    }

    private static ListenerLandings of(ServerLevel level) {
        return level.getServer().getDataStorage().computeIfAbsent(TYPE);
    }

    /** A crew has come down at {@code at}. A record that cannot be read is left as it is. */
    static void add(ServerLevel level, Vec3 at) {
        ListenerLandings data = of(level);
        data.state.readable().ifPresent(landings -> {
            if (!isNear(level, at, ONE_LANDING)) {
                landings.add(GlobalPos.of(level.dimension(), BlockPos.containing(at)));
                data.setDirty();
            }
        });
    }

    /** Whether a crew came down within {@code blocks} of {@code at}. One that cannot be read says no. */
    static boolean isNear(ServerLevel level, Vec3 at, double blocks) {
        return of(level).state.readable().orElse(List.of()).stream()
                .anyMatch(landing -> landing.dimension().equals(level.dimension())
                        && Vec3.atBottomCenterOf(landing.pos()).closerThan(at, blocks));
    }
}
