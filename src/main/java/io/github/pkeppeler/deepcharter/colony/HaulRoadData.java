package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
 * The Haul Road's saved state: where it was built ({@link HaulRoad}), and what it has already given out, so each player
 * takes the hauler's supplies once and finds the vein full once. Versioned as {@link ColonySite} is.
 */
public final class HaulRoadData extends SavedData {
    private static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "haul_road");

    /**
     * @param supplied the players who have taken their supplies from the hauler
     * @param veined   the players the vein has been filled for
     * @param graded   true once the land is levelled: the grade reads the natural ground, so it is done once
     * @param fuseGone true once the hauler's gate fuse has been taken
     */
    private record Body(
            Optional<HaulRoad> road, Set<UUID> supplied, Set<UUID> veined, boolean fuseGone, boolean graded) {
        private static final Body NONE = new Body(Optional.empty(), Set.of(), Set.of(), false, false);

        private static final Codec<Set<UUID>> PLAYERS = UUIDUtil.CODEC.listOf().xmap(Set::copyOf, List::copyOf);

        private static final com.mojang.serialization.MapCodec<Body> CODEC =
                RecordCodecBuilder.mapCodec(instance -> instance.group(
                                HaulRoad.CODEC.optionalFieldOf("road").forGetter(Body::road),
                                PLAYERS.fieldOf("supplied").forGetter(Body::supplied),
                                PLAYERS.fieldOf("veined").forGetter(Body::veined),
                                Codec.BOOL.fieldOf("fuse_gone").forGetter(Body::fuseGone),
                                Codec.BOOL.fieldOf("graded").forGetter(Body::graded))
                        .apply(instance, Body::new));
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());

    static final Codec<HaulRoadData> CODEC = VERSIONED_CODEC.xmap(HaulRoadData::new, HaulRoadData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<HaulRoadData> TYPE =
            new SavedDataType<>(ID, HaulRoadData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    HaulRoadData() {
        this.state = SavedState.fresh(ID, VERSION, Body.NONE);
    }

    private HaulRoadData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    static HaulRoadData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** The data if it is readable; otherwise empty, after logging that once. */
    static Optional<HaulRoadData> readable(MinecraftServer server) {
        return Optional.of(get(server)).filter(data -> data.state.isReadable());
    }

    Optional<HaulRoad> road() {
        return state.orThrow().road();
    }

    boolean supplied(UUID player) {
        return state.orThrow().supplied().contains(player);
    }

    boolean veined(UUID player) {
        return state.orThrow().veined().contains(player);
    }

    boolean fuseGone() {
        return state.orThrow().fuseGone();
    }

    boolean graded() {
        return state.orThrow().graded();
    }

    void gradedLand() {
        Body body = state.orThrow();
        set(new Body(body.road(), body.supplied(), body.veined(), body.fuseGone(), true));
    }

    void built(HaulRoad road) {
        Body body = state.orThrow();
        set(new Body(Optional.of(road), body.supplied(), body.veined(), body.fuseGone(), body.graded()));
    }

    void supply(UUID player, boolean tookFuse) {
        Body body = state.orThrow();
        set(new Body(
                body.road(), with(body.supplied(), player), body.veined(), body.fuseGone() || tookFuse, body.graded()));
    }

    void fillVeinFor(UUID player) {
        Body body = state.orThrow();
        set(new Body(body.road(), body.supplied(), with(body.veined(), player), body.fuseGone(), body.graded()));
    }

    private void set(Body body) {
        state.set(body);
        setDirty();
    }

    private static Set<UUID> with(Set<UUID> players, UUID player) {
        Set<UUID> more = new HashSet<>(players);
        more.add(player);
        return Set.copyOf(more);
    }
}
