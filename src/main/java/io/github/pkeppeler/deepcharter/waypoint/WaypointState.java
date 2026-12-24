package io.github.pkeppeler.deepcharter.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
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
 * @param before the id of the one that had the line until a new wreck took it, which gets it back
 * @param wreck the player's last wreck that was noticed, so a tow of it is not taken for a new one
 */
public record WaypointState(
        boolean unlocked,
        int nextId,
        List<Waypoint> waypoints,
        Optional<Integer> followed,
        Optional<Integer> before,
        Optional<UUID> wreck) {
    static final int VERSION = 1;

    /** The most one player can have. */
    public static final int MOST = 32;

    public static final WaypointState NONE =
            new WaypointState(false, 1, List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    static final MapCodec<WaypointState> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.BOOL.fieldOf("unlocked").forGetter(WaypointState::unlocked),
                    Codec.INT.fieldOf("next_id").forGetter(WaypointState::nextId),
                    // Held to the most there can be: the client refuses a longer list, and an edited save may have one.
                    Waypoint.CODEC
                            .listOf()
                            .xmap(WaypointState::held, held -> held)
                            .fieldOf("waypoints")
                            .forGetter(WaypointState::waypoints),
                    Codec.INT.optionalFieldOf("followed").forGetter(WaypointState::followed),
                    Codec.INT.optionalFieldOf("before").forGetter(WaypointState::before),
                    UUIDUtil.CODEC.optionalFieldOf("wreck").forGetter(WaypointState::wreck))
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
            ByteBufCodecs.optional(ByteBufCodecs.VAR_INT),
            WaypointState::before,
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
            WaypointState::wreck,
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

    private static List<Waypoint> held(List<Waypoint> saved) {
        if (saved.size() <= MOST) {
            return saved;
        }
        // Said once: the next save holds only what is kept. No name goes to the log, as they are the player's own.
        DeepCharter.LOGGER.warn(
                "A player's saved waypoints are more than the {} there can be: the newest {} are dropped",
                MOST,
                saved.size() - MOST);
        return saved.subList(0, MOST);
    }

    public boolean full() {
        return waypoints.size() >= MOST;
    }

    public Optional<Waypoint> find(int id) {
        return waypoints.stream().filter(waypoint -> waypoint.id() == id).findFirst();
    }

    WaypointState withUnlocked() {
        return new WaypointState(true, nextId, waypoints, followed, before, wreck);
    }

    /** With one more; the caller has checked that it is allowed and that there is room. */
    WaypointState with(String name, WaypointMark mark, Waypoint.Spot spot) {
        List<Waypoint> more = Stream.concat(waypoints.stream(), Stream.of(new Waypoint(nextId, name, mark, spot, true)))
                .toList();
        return new WaypointState(unlocked, nextId + 1, more, followed, before, wreck);
    }

    WaypointState changed(int id, UnaryOperator<Waypoint> change) {
        List<Waypoint> next = waypoints.stream()
                .map(waypoint -> waypoint.id() == id ? change.apply(waypoint) : waypoint)
                .toList();
        return new WaypointState(unlocked, nextId, next, followed, before, wreck);
    }

    WaypointState without(int id) {
        List<Waypoint> next =
                waypoints.stream().filter(waypoint -> waypoint.id() != id).toList();
        return new WaypointState(unlocked, nextId, next, followed, before, wreck).notFollowing(id);
    }

    /** Shows or hides one. A hidden one is followed no longer, so the line is free for the wreck. */
    WaypointState showing(int id, boolean shown) {
        WaypointState next = changed(id, waypoint -> waypoint.shown(shown));
        return shown ? next : next.notFollowing(id);
    }

    /** With {@code id} followed no longer, now or once the wreck is gone. */
    private WaypointState notFollowing(int id) {
        return new WaypointState(
                unlocked,
                nextId,
                waypoints,
                followed.filter(now -> now != id),
                before.filter(then -> then != id),
                wreck);
    }

    /** Follows one of them, and shows it. */
    WaypointState following(int id) {
        if (find(id).isEmpty()) {
            return this;
        }
        List<Waypoint> next = changed(id, waypoint -> waypoint.shown(true)).waypoints;
        return new WaypointState(unlocked, nextId, next, Optional.of(id), Optional.empty(), wreck);
    }

    /** As the player asked: nothing takes the line back from the wreck by itself. */
    WaypointState followingTheWreck() {
        return new WaypointState(unlocked, nextId, waypoints, Optional.empty(), Optional.empty(), wreck);
    }

    /**
     * As it is now that the player's Mole is the wreck {@code now}, if it is one, and {@code leads} says whether that
     * lies out there to be led to: not home, not hidden. A wreck not noticed before takes the line, once. When it leads
     * nowhere any more, the waypoint it took the line from has it again, as the player did not choose to lose it.
     */
    WaypointState seeingWreck(Optional<UUID> now, boolean leads) {
        Optional<UUID> seen = now.or(() -> wreck);
        if (leads && !seen.equals(wreck)) {
            return new WaypointState(unlocked, nextId, waypoints, Optional.empty(), followed.or(() -> before), seen);
        }
        if (!leads && followed.isEmpty() && before.isPresent()) {
            return new WaypointState(unlocked, nextId, waypoints, before, Optional.empty(), seen);
        }
        return new WaypointState(unlocked, nextId, waypoints, followed, before, seen);
    }
}
