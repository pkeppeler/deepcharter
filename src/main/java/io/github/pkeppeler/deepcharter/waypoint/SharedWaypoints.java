package io.github.pkeppeler.deepcharter.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The waypoints that players have shared with their charter (#2290, ADR 0237), so a crewmate has them while their owner
 * is offline. The owner's own list ({@link WaypointState}) stays the owner's: a copy lies here for as long as it is
 * shared, and follows its name and icon. Who leaves the charter takes theirs along. Server thread.
 */
public final class SharedWaypoints extends SavedData {
    static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "shared_waypoints");

    /**
     * One of them.
     *
     * @param number tells it from every other of the charter's, so a client can name it without naming its owner
     * @param owner who shared it
     * @param waypoint the owner's, by the owner's id for it; whether the owner hides it is theirs alone
     * @param hiddenBy the crewmates who have hidden it for themselves
     */
    record Shared(int number, UUID owner, Waypoint waypoint, List<UUID> hiddenBy) {
        private static final Codec<Shared> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("number").forGetter(Shared::number),
                        UUIDUtil.CODEC.fieldOf("owner").forGetter(Shared::owner),
                        Waypoint.CODEC.fieldOf("waypoint").forGetter(Shared::waypoint),
                        UUIDUtil.CODEC.listOf().fieldOf("hidden_by").forGetter(Shared::hiddenBy))
                .apply(instance, Shared::new));

        Shared {
            hiddenBy = List.copyOf(hiddenBy);
        }

        private Shared hidden(UUID viewer, boolean hide) {
            Stream<UUID> others = hiddenBy.stream().filter(id -> !id.equals(viewer));
            return new Shared(
                    number, owner, waypoint, (hide ? Stream.concat(others, Stream.of(viewer)) : others).toList());
        }
    }

    /** One charter's, oldest first, and the number the next one gets. */
    private record Crew(CharterId charter, int next, List<Shared> shared) {
        private static final Codec<Crew> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Crew::charter),
                        Codec.INT.fieldOf("next").forGetter(Crew::next),
                        Shared.CODEC.listOf().fieldOf("shared").forGetter(Crew::shared))
                .apply(instance, Crew::new));

        Crew with(UnaryOperator<Stream<Shared>> change) {
            return new Crew(charter, next, change.apply(shared.stream()).toList());
        }
    }

    private record Body(List<Crew> crews) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(
                instance -> instance.group(Crew.CODEC.listOf().fieldOf("crews").forGetter(Body::crews))
                        .apply(instance, Body::new));
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC);
    private static final Codec<SharedWaypoints> CODEC =
            VERSIONED_CODEC.xmap(SharedWaypoints::new, SharedWaypoints::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<SharedWaypoints> TYPE =
            new SavedDataType<>(ID, SharedWaypoints::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Crew>> state;

    SharedWaypoints() {
        this.state = SavedState.fresh(ID, VERSION, new HashMap<>());
    }

    private SharedWaypoints(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Map<CharterId, Crew> crews = new HashMap<>();
            body.crews().forEach(crew -> crews.put(crew.charter(), crew));
            return crews;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(crews -> new Body(new ArrayList<>(crews.values())));
    }

    /** The world's, or empty when they cannot be read, which is logged once: nothing is shared then. Never throws. */
    static Optional<SharedWaypoints> readable(MinecraftServer server) {
        SharedWaypoints shared = server.getDataStorage().computeIfAbsent(TYPE);
        return shared.state.isReadable() ? Optional.of(shared) : Optional.empty();
    }

    /** What is shared with {@code charter}, oldest first. */
    List<Shared> of(CharterId charter) {
        Crew crew = state.orThrow().get(charter);
        return crew == null ? List.of() : crew.shared();
    }

    /** Shares {@code waypoint} of {@code owner} with {@code charter}. Once is enough. */
    void share(CharterId charter, UUID owner, Waypoint waypoint) {
        Crew crew = state.orThrow().getOrDefault(charter, new Crew(charter, 1, List.of()));
        if (crew.shared().stream().noneMatch(is(owner, waypoint.id()))) {
            Shared added = new Shared(crew.next(), owner, waypoint.shown(true), List.of());
            put(new Crew(
                    charter,
                    crew.next() + 1,
                    Stream.concat(crew.shared().stream(), Stream.of(added)).toList()));
        }
    }

    /** Takes {@code owner}'s waypoint {@code id} back from {@code charter}. */
    void unshare(CharterId charter, UUID owner, int id) {
        change(charter, shared -> shared.filter(is(owner, id).negate()));
    }

    /** Takes back all that {@code owner} shared with {@code charter}, which they have left. */
    void leave(CharterId charter, UUID owner) {
        change(charter, shared -> shared.filter(one -> !one.owner().equals(owner)));
    }

    /** The name or the icon of {@code owner}'s {@code waypoint} is another now. */
    void follow(CharterId charter, UUID owner, Waypoint waypoint) {
        change(
                charter,
                shared -> shared.map(one -> is(owner, waypoint.id()).test(one)
                        ? new Shared(one.number(), owner, waypoint.shown(true), one.hiddenBy())
                        : one));
    }

    /** Hides number {@code number} from {@code viewer} alone, or shows it to them again. */
    void hide(CharterId charter, int number, UUID viewer, boolean hide) {
        change(charter, shared -> shared.map(one -> one.number() == number ? one.hidden(viewer, hide) : one));
    }

    private static Predicate<Shared> is(UUID owner, int id) {
        return one -> one.owner().equals(owner) && one.waypoint().id() == id;
    }

    private void change(CharterId charter, UnaryOperator<Stream<Shared>> change) {
        Crew before = state.orThrow().get(charter);
        if (before != null) {
            Crew after = before.with(change);
            if (!after.equals(before)) {
                put(after);
            }
        }
    }

    private void put(Crew crew) {
        state.orThrow().put(crew.charter(), crew);
        setDirty();
    }
}
