package io.github.pkeppeler.deepcharter.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * One player's waypoints (#2289, ADR 0224).
 *
 * @param unlocked whether they may place new ones: true for good once they have been aboard a pod with Map memory
 * @param nextId the id the next one gets
 * @param waypoints theirs, oldest first
 * @param followed the id of the one with the line under the objective; empty when that is their own wreck's
 * @param wreckLies whether their own wreck lay somewhere to be found when last checked, so a new one is noticed
 */
public record WaypointState(
        boolean unlocked, int nextId, List<Waypoint> waypoints, Optional<Integer> followed, boolean wreckLies) {
    static final int VERSION = 1;

    /** The most one player can have. */
    public static final int MOST = 32;

    public static final WaypointState NONE = new WaypointState(false, 1, List.of(), Optional.empty(), false);

    static final MapCodec<WaypointState> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("unlocked").forGetter(WaypointState::unlocked),
                    Codec.INT.fieldOf("next_id").forGetter(WaypointState::nextId),
                    Waypoint.CODEC.listOf().fieldOf("waypoints").forGetter(WaypointState::waypoints),
                    Codec.INT.optionalFieldOf("followed").forGetter(WaypointState::followed),
                    Codec.BOOL.fieldOf("wreck_lies").forGetter(WaypointState::wreckLies))
            .apply(instance, WaypointState::new));

    static final StreamCodec<ByteBuf, WaypointState> STREAM = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            WaypointState::unlocked,
            ByteBufCodecs.VAR_INT,
            WaypointState::nextId,
            Waypoint.STREAM.apply(ByteBufCodecs.list(MOST)),
            WaypointState::waypoints,
            ByteBufCodecs.optional(ByteBufCodecs.VAR_INT),
            WaypointState::followed,
            ByteBufCodecs.BOOL,
            WaypointState::wreckLies,
            WaypointState::new);

    /** On the player: saved with them, kept through a death, and sent to their own client alone. */
    public static final AttachmentType<Versioned<WaypointState>> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waypoints"),
            builder -> builder.persistent(Versioned.codec(VERSION, BODY))
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(NONE))
                    .syncWith(Versioned.streamCodec(VERSION, STREAM), AttachmentSyncPredicate.targetOnly()));

    /** Loads the class, which registers the attachment. */
    static void register() {}

    public WaypointState {
        waypoints = List.copyOf(waypoints);
    }

    public boolean full() {
        return waypoints.size() >= MOST;
    }

    public Optional<Waypoint> find(int id) {
        return waypoints.stream().filter(waypoint -> waypoint.id() == id).findFirst();
    }

    WaypointState withUnlocked() {
        return new WaypointState(true, nextId, waypoints, followed, wreckLies);
    }

    /** With one more; the caller has checked that it is allowed and that there is room. */
    WaypointState with(String name, WaypointMark mark, Waypoint.Spot spot) {
        List<Waypoint> more = Stream.concat(waypoints.stream(), Stream.of(new Waypoint(nextId, name, mark, spot, true)))
                .toList();
        return new WaypointState(unlocked, nextId + 1, more, followed, wreckLies);
    }

    WaypointState changed(int id, UnaryOperator<Waypoint> change) {
        List<Waypoint> next = waypoints.stream()
                .map(waypoint -> waypoint.id() == id ? change.apply(waypoint) : waypoint)
                .toList();
        return new WaypointState(unlocked, nextId, next, followed, wreckLies);
    }

    WaypointState without(int id) {
        List<Waypoint> next =
                waypoints.stream().filter(waypoint -> waypoint.id() != id).toList();
        return new WaypointState(unlocked, nextId, next, followed, wreckLies).notFollowing(id);
    }

    /** Shows or hides one. A hidden one is followed no longer, so the line is free for the wreck. */
    WaypointState showing(int id, boolean shown) {
        WaypointState next = changed(id, waypoint -> waypoint.shown(shown));
        return shown ? next : next.notFollowing(id);
    }

    private WaypointState notFollowing(int id) {
        return followed.filter(now -> now == id).isPresent() ? followingTheWreck() : this;
    }

    /** Follows one of them, and shows it. */
    WaypointState following(int id) {
        if (find(id).isEmpty()) {
            return this;
        }
        List<Waypoint> next = changed(id, waypoint -> waypoint.shown(true)).waypoints;
        return new WaypointState(unlocked, nextId, next, Optional.of(id), wreckLies);
    }

    WaypointState followingTheWreck() {
        return new WaypointState(unlocked, nextId, waypoints, Optional.empty(), wreckLies);
    }

    /**
     * As it is now that the player's own wreck lies somewhere to be found, or no longer does. A new wreck takes the
     * line from a waypoint followed before it, until the player follows one again.
     */
    WaypointState seeingWreck(boolean lies) {
        if (lies == wreckLies) {
            return this;
        }
        return new WaypointState(unlocked, nextId, waypoints, lies ? Optional.empty() : followed, lies);
    }
}
