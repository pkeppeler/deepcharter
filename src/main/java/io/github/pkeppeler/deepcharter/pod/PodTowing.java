package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.netty.buffer.ByteBuf;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The tow cable between two pods. A person on foot, holding a {@link PodRegistry#TOW_CABLE}, right-clicks one pod to
 * pick it and then another within {@link TowTuning#reachFor} of it: the first pod tows the second. Right-clicking a
 * towed pod with the cable takes it off. A person in a pod cannot work the cable (#1605): the crosshair of a seated
 * player meets their own hull, so the click only ever picked the pod they sat in. A pod moved where its owner did not
 * choose needs a rule for who may do it: a player may hook a pod only when {@link PodComponents#mayAccess} lets their
 * charter at it, and the tower's charter or the towed pod's owner charter may free it, so an owner can always recover a
 * pod someone else towed. A wreck is towed home the same way, but cannot be the tower.
 *
 * <p>The first click is a person's attachment, {@link #PICK}, synced to that person only (the client draws a line from
 * the pod to them) and never saved. It ends by the hook, a click on nothing with the cable ({@link TowCableItem}), the
 * cable leaving the hands, the person boarding a pod, the pod going, or {@link TowTuning#pickTicks}; a refused second
 * click keeps it.
 *
 * <p>Pods can overlap (one parked on another's roof, or through it), so a click is read against every pod under the
 * crosshair ({@link #underCrosshair}, #1961): the first click picks the nearest that may tow, a sneak-click picks the
 * next, and the second click hooks the nearest that is not the picked pod. Only a plain click that can neither hook nor
 * pick takes the cable off the nearest towed pod under the crosshair. The pick never lands on a pod the person's
 * charter cannot tow, the line names the pod ({@link #nameOf}), and the client outlines it for the person alone.
 *
 * <p>The link is one versioned attachment on the towed pod, {@link #STATE}, holding the tower's UUID. It is saved and synced, and a
 * pod keeps its UUID when a breach recreates it, so the link outlives unloading and crossing. While the tower is in the towed pod's
 * level the towed pod passes through blocks ({@link PodEvents#IGNORES_BLOCK_COLLISION}), hangs or trails on a line of
 * {@link TowTuning#trailDistance} from the tower, moved at the end of each tick ({@link PodEvents#AFTER_TICK}, see {@link #follow}),
 * and its mass and its cargo's cut the tower's lift ({@link PodEvents#EXTRA_MASS}). With no tower in the level it is an ordinary pod
 * that still remembers the cable. A pod freed, or left by its tower, inside blocks is moved to the nearest open space. A tower with a
 * player crossing a breach carries the pod it tows across with it, to the trail distance from the tower or the nearest open place
 * to it in the tower's sight; with none the cable parts. The client draws the cable as a chain of links between the
 * two pods (see {@code TowChainRenderer}).
 *
 * <p>The tower's end of the link is a line of {@link TowCables}, a saved index by which a tower knows of a tow whose
 * ground is not loaded (#2590). A tower that leaves the world for good marks its lines as cut, and a towed pod whose
 * line is, or that has none and whose tower is neither loaded nor on record ({@link #isCut}), comes off its cable once
 * its ground ticks.
 *
 * <p>A tower tows one pod, a towed pod tows none, and a pod is on one cable. The listeners run every tick and on a crossing, so they
 * never throw on an unreadable state: they log once for each pod and read it as no cable. {@link #attach} and {@link #detach} are
 * explicit changes and do throw.
 */
public final class PodTowing {
    public static final int VERSION = 1;

    /** Blocks along a search line between the candidate positions for a pod to leave rock by. */
    private static final double OPEN_STEP = 0.25;
    /** Blocks a pod is moved at most to leave rock when its tower gives no direction. */
    private static final double OPEN_REACH = 8.0;

    private static final Vec3[] OPEN_DIRECTIONS = {
        new Vec3(0, 1, 0),
        new Vec3(1, 0, 0),
        new Vec3(-1, 0, 0),
        new Vec3(0, 0, 1),
        new Vec3(0, 0, -1),
        new Vec3(0, -1, 0)
    };

    /** Pods that found no open space to leave rock for, so a tick path logs once for each pod. */
    private static final Set<PodEntity> STUCK_LOGGED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    /** The motion of each towed pod on its line. Server only and not saved: a loaded pod starts at rest with no path behind its tower. */
    private static final Map<PodEntity, Line> LINES = Collections.synchronizedMap(new WeakHashMap<>());

    /** Ticks after a pick in which the item use of the same click is not a click on nothing; under a next click. */
    private static final int PICK_GRACE_TICKS = 5;

    private static final double EPSILON = 1e-7;
    /** Blocks the room beside a point of the path is measured short of its walls: rounding puts no hull in one. */
    private static final double ROOM_SKIN = 1e-4;
    /** The order in which that room is measured: down first, so a taller pod stands where its tower flew. */
    private static final List<Direction.Axis> GROWTH = List.of(Direction.Axis.Y, Direction.Axis.X, Direction.Axis.Z);

    /** Blocks a tick the line must drag a towed pod, across the ground, for it to turn toward the drag. */
    private static final double TRAIL_MIN_DRAG = 0.02;
    /** Degrees a tick a towed pod turns toward the way it is dragged. */
    private static final float TRAIL_TURN_DEGREES = 10f;
    /**
     * Blocks a pod hangs below its tower at least for the line to drape over a lip: beside it a line that is blocked is not a line
     * over an edge. 0.25, not more: a hull's bottom corners meet a lip at about 0.46 of drop.
     */
    private static final double DRAPE_MIN_DROP = 0.25;
    /** Blocks a pod may be past the length of its line and still count as on it: the clamp onto the line's sphere leaves rounding. */
    private static final double LINE_SLACK = 1e-3;
    /**
     * Blocks past its line's length that a pod sliding along a wall may be: the wall takes the part of the pull across
     * it. More, and something other than that wall holds the pod.
     */
    private static final double SLIDE_SLACK = 0.25;
    /**
     * Blocks a tick that a pod is pulled to its place on the line, over what its tower flies: it catches up, with no
     * yank.
     */
    private static final double SLIDE_REACH = 0.5;
    /** Blocks a towed pod moves in a tick at most (#2781), but for one whose tower itself falls faster. */
    private static final double STEP_REACH = 1.0;
    /** Blocks that a pull must bring the pod nearer to its place on the path, or a corner of the rock holds it. */
    private static final double PULL_LEAST = 1e-3;
    /** Blocks aside that a pod caught on an edge is drawn at most, to pass it: past a pillar, for the widest hull. */
    private static final double EDGE_REACH = 2.5;
    /** Blocks that it must then have open on its way for the edge to be passed. */
    private static final double EDGE_PASSED = 0.5;

    /**
     * Ticks between two looks for a way round an edge, by a pod that found none: the look is the dearest part of a
     * tick.
     */
    private static final int EDGE_WAIT = 10;

    private static final Direction[] EDGE_WAYS = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN
    };
    /** Share of its tower's flight by which a line hooked longer than it is drawn in. */
    private static final double DRAW_IN = 0.25;
    /** Blocks that a pod out of its line must come nearer to it, over the ticks that make it stuck, not to be. */
    private static final double NEARER_LEAST = 0.1;
    /**
     * Blocks that a tow goes at once through stone that lava and water left: a line's length and what its tower flew
     * while the tow waited.
     */
    private static final double LEAP_REACH = 10.0;
    /** Ticks between two looks for a way through formed stone: under half of {@link TowTuning#stuckTicks}. */
    private static final int STONE_WAIT = 4;
    /** Every order in which a hull can go along the three axes, one after another. */
    private static final List<List<Direction.Axis>> AXIS_ORDERS = List.of(
            List.of(Direction.Axis.Y, Direction.Axis.X, Direction.Axis.Z),
            List.of(Direction.Axis.Y, Direction.Axis.Z, Direction.Axis.X),
            List.of(Direction.Axis.X, Direction.Axis.Y, Direction.Axis.Z),
            List.of(Direction.Axis.Z, Direction.Axis.Y, Direction.Axis.X),
            List.of(Direction.Axis.X, Direction.Axis.Z, Direction.Axis.Y),
            List.of(Direction.Axis.Z, Direction.Axis.X, Direction.Axis.Y));
    /** Ticks a tow must follow for the next time it is stuck to be a new case, with its own line and chime. */
    private static final int FREE_TICKS = 20;
    /** Blocks of open space around a pod for the line to drape over a lip for it: in a shaft or a tunnel the pod follows the path instead. */
    private static final double DRAPE_ROOM = 0.5;
    /** Share of a block's half diagonal that a lip the line drapes over stands off the block, so that the line clears it. */
    private static final double DRAPE_CLEARANCE = 0.04;
    /** Blocks the tower moves between two points of the path it leaves. */
    private static final double PATH_STEP = 0.25;
    /**
     * Blocks from the towed pod within which it looks for its way: more than any cable and the path kept behind it.
     * Never more than 32: a pod that ticks has two rings of chunks loaded round its own, and past them a look loads
     * chunks itself, on the server's thread.
     */
    private static final double LOOK_REACH = 32.0;
    /** Blocks of path kept behind the line's length: where a tow that is stuck lies when its crew is told of it. */
    private static final double PATH_TAIL = 6.0;
    /** Blocks of the way before a stuck tow, past its own length, that are looked at for what holds it. */
    private static final double CAUSE_STRETCH = 4.0;
    /** Blocks standing in that way, at most, for the way to count as one that was wide enough and closed. */
    private static final int CAUSE_BLOCKS = 8;
    /** Blocks the tower moves in one tick, at the least, for it to have been teleported: more than the fastest fall. */
    private static final double PATH_JUMP = 4.0;
    /** Blocks a breach crossing shortens the towed pod's arrival distance by, for each try, when the place is not open. */
    private static final double ARRIVAL_STEP = 0.5;
    /** Ticks between two renewals of the ticket that keeps a towed pod's chunk ticking: well under the ticket's 40. */
    private static final int TICKET_INTERVAL = 5;
    /** Ticks between two looks at a towed pod's line in {@link TowCables}. */
    private static final int NOTE_INTERVAL = 20;
    /**
     * Ticks a pod with a cut cable has ticked before it is freed: time for a tower that nobody has on record to load
     * beside it. Every other tower is known at once.
     */
    static final int CUT_GRACE_TICKS = 100;
    /** The ticket radius that makes its chunk tick entities, as an ender pearl's does. */
    private static final int TICKET_RADIUS = 2;

    /** Where the tower was when its tow last ticked, and the game time of it. */
    private record Sighting(Vec3 at, long time) {}

    /**
     * What the crew of a stuck tow reads, with the blocks that the line names and whether it names lava at one of them.
     */
    private record Cause(Component line, Map<BlockPos, Block> named, boolean lava) {
        /** A line that names no block, so that nothing outdates it. */
        static Cause unnamed(Component line) {
            return new Cause(line, Map.of(), false);
        }

        boolean outdated(Level level) {
            return named.entrySet().stream()
                            .anyMatch(block ->
                                    !level.getBlockState(block.getKey()).is(block.getValue()))
                    || lava != lavaAt(level, named.keySet());
        }
    }

    /** How a towed pod moves on its line: its speed, whether it rests on a floor, and the path its tower has taken. */
    private static final class Line {
        Vec3 velocity = Vec3.ZERO;
        boolean resting;
        /** How far past its line the pod was in each of the last ticks in a row that it did not follow. */
        final ArrayDeque<Double> outs = new ArrayDeque<>();
        /** Ticks in a row that it has followed. */
        int freeTicks;
        /** What the crew reads of this case: decided when it is first said, and again once it is outdated. */
        private @Nullable Cause cause;
        /** Whether the tower's crew has heard the chime for this case. */
        boolean chimed;
        /** The game time from which the tower's crew may be told of it again. */
        long sayStuckAt;
        /** The lip the line is draped over while the tower does not see the pod, in the middle-of-the-hull space the line is measured in. */
        Optional<Vec3> bend = Optional.empty();
        /**
         * How long the line is now: as long as the pods were apart when it was hooked, or first ticked after a load, so
         * that neither moves the pod; then never longer than they are, down to its length when taut.
         */
        double length = Double.POSITIVE_INFINITY;
        /** The places by which the pod is on its way round an edge that holds it, the next one first. */
        final ArrayDeque<Vec3> round = new ArrayDeque<>();
        /** Ticks until the pod looks for such a way again. */
        int edgeWait;
        /** Ticks until the pod looks for a way through formed stone again. */
        int stoneWait;

        private @Nullable Sighting seen;
        /** Where the tower has been, newest first, {@link #PATH_STEP} apart, for as far back as the line is long. */
        private final ArrayDeque<Vec3> path = new ArrayDeque<>();

        /** How far the tower came since the last tick, 0 when the pod did not tick then: it was not there to see. */
        double towerStep(Vec3 anchor, long now) {
            double step = seen != null && seen.time() == now - 1 ? seen.at().distanceTo(anchor) : 0;
            seen = new Sighting(anchor, now);
            return step;
        }

        /** Fits the line to pods {@code apart} from each other, its tower {@code flown} since the last tick. */
        void fit(double rope, double apart, double flown) {
            length = Math.max(rope, Math.min(Math.min(length, reach()), apart) - DRAW_IN * flown);
        }

        /**
         * Adds the tower's place to the path and drops what lies further back than {@code rope} and {@link #PATH_TAIL}.
         */
        void remember(Vec3 anchor, double rope) {
            Vec3 last = path.peekFirst();
            if (last != null && last.distanceToSqr(anchor) > PATH_JUMP * PATH_JUMP) {
                path.clear();
                last = null;
            }
            retrace(anchor);
            last = path.peekFirst();
            if (last == null || last.distanceToSqr(anchor) >= PATH_STEP * PATH_STEP) {
                path.addFirst(anchor);
            }
            double arc = 0;
            Vec3 previous = anchor;
            boolean past = false;
            for (Iterator<Vec3> it = path.iterator(); it.hasNext(); ) {
                Vec3 point = it.next();
                if (past) {
                    it.remove();
                    continue;
                }
                arc += previous.distanceTo(point);
                previous = point;
                past = arc > rope + PATH_TAIL;
            }
        }

        /** Takes in the path that a tower on its way back has flown twice, up to the oldest point it is at again. */
        private void retrace(Vec3 anchor) {
            int back = 0;
            int at = 0;
            for (Vec3 point : path) {
                at++;
                if (point.distanceToSqr(anchor) < PATH_STEP * PATH_STEP) {
                    back = at;
                }
            }
            for (int i = 1; i < back; i++) {
                path.removeFirst();
            }
        }

        /** How long the path is from {@code anchor} to its oldest point. */
        double pathLength(Vec3 anchor) {
            double arc = 0;
            Vec3 previous = anchor;
            for (Vec3 point : path) {
                arc += previous.distanceTo(point);
                previous = point;
            }
            return arc;
        }

        /**
         * Where on the path the towed pod may be put, best first: the point {@code rope} blocks back along it from {@code anchor}, and the
         * two points of the path either side of that, which are places the tower itself has been, so a corner that the straight
         * piece between them cuts is not. If the path is shorter than {@code rope}, its oldest point. Empty if there is no path.
         */
        List<Vec3> pathPoints(Vec3 anchor, double rope) {
            Vec3 previous = anchor;
            double left = rope;
            for (Vec3 point : path) {
                double segment = previous.distanceTo(point);
                if (segment >= left) {
                    Vec3 between = segment < EPSILON
                            ? previous
                            : previous.add(point.subtract(previous).scale(left / segment));
                    return List.of(between, point, previous);
                }
                left -= segment;
                previous = point;
            }
            return path.isEmpty() ? List.of() : List.of(previous);
        }
    }

    /**
     * Server only, not saved: the game tick each person picked their pod at. Weak, and holds no entity, so a person who
     * leaves keeps nothing.
     */
    private static final Map<ServerPlayer, Long> PICKED_AT = Collections.synchronizedMap(new WeakHashMap<>());

    /** The pod this one is towed by, if any. */
    public record State(Optional<UUID> tower) {
        public static final State EMPTY = new State(Optional.empty());
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        UUIDUtil.CODEC.optionalFieldOf("tower").forGetter(State::tower))
                .apply(instance, State::new));
        public static final StreamCodec<ByteBuf, State> STREAM =
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).map(State::new, State::tower);
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_towing"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** The pod a person has picked with the cable, the first click of a hook. */
    public record Pick(Optional<UUID> pod) {
        public static final Pick EMPTY = new Pick(Optional.empty());
        public static final StreamCodec<ByteBuf, Pick> STREAM =
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).map(Pick::new, Pick::pod);
    }

    public static final int PICK_VERSION = 1;

    /**
     * Not persistent: a pick is a session's, and a new session starts with none. {@link Versioned} is for the sync, so
     * that a client on another build reads it as a marker. Synced to the person only: nobody else draws the line.
     */
    public static final AttachmentType<Versioned<Pick>> PICK = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_pick"),
            builder -> builder.initializer(() -> Versioned.of(Pick.EMPTY))
                    .syncWith(Versioned.streamCodec(PICK_VERSION, Pick.STREAM), AttachmentSyncPredicate.targetOnly()));

    /** Why a cable cannot be fitted from one pod to another. */
    public enum Refusal {
        NOT_ON_FOOT,
        TOWER_IS_WRECK,
        NOT_ALLOWED_TO_TOW,
        NOT_ALLOWED_TO_FREE,
        SAME_POD,
        TOO_FAR,
        ALREADY_TOWED,
        TOWER_IS_TOWED,
        TOWED_TOWS,
        ALREADY_TOWING,
        TOO_HEAVY_FOR_TUG,
        /** Growth holds it to the ground ({@link PodGrowth}). */
        GROWN_IN,
        UNREADABLE;

        /** The refusal's line, with the figures of {@code towed} where it names them. */
        public Component message(PodEntity towed) {
            if (this != TOO_HEAVY_FOR_TUG) {
                return message();
            }
            PodLoad load = PodLoad.of(towed);
            return Component.translatable(
                    "message.deepcharter.towing.refused.too_heavy_for_tug",
                    load.shownLoad(),
                    (int) Math.floor(load.climbLimit()),
                    (int) Math.floor(load.load() - load.climbLimit()) + 1);
        }

        /** For a refusal that names no figures of a pod. */
        public Component message() {
            if (this == TOO_HEAVY_FOR_TUG) {
                throw new IllegalStateException("this refusal names the towed pod's load: give message the pod");
            }
            String key = "message.deepcharter.towing.refused." + name().toLowerCase(Locale.ROOT);
            return this == TOO_FAR ? Component.translatable(key, reachBlocks()) : Component.translatable(key);
        }
    }

    private PodTowing() {}

    public static void init() {
        PodEvents.EXTRA_MASS.register(PodTowing::towedMass);
        PodEvents.IGNORES_BLOCK_COLLISION.register(pod -> tower(pod).isPresent());
        PodEvents.AFTER_TICK.register(PodTowing::keepLine);
        PodEvents.AFTER_TICK.register(PodTowing::follow);
        PodEvents.AFTER_TICK.register(PodTowing::keepTowedChunksTicking);
        BreachEvents.CROSSED.register(PodTowing::carryAcross);
        UseEntityCallback.EVENT.register(PodTowing::onUse);
        ServerTickEvents.END_SERVER_TICK.register(PodTowing::lapsePicks);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof PodEntity pod) {
                noteUnlessCut(pod);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register(PodTowing::onUnload);
        ServerLifecycleEvents.SERVER_STOPPING.register(PodTowing::noteLoaded);
    }

    /**
     * The UUID of the pod the person has picked with the cable, whether or not it is in the world. Safe on either side.
     */
    public static Optional<UUID> pickedPodId(Player person) {
        return Versioned.readable(person, PICK).flatMap(Pick::pod);
    }

    /** Server only: the person picks {@code pod} as the first of the two to hook. */
    private static void pick(ServerPlayer person, PodEntity pod) {
        person.setAttached(PICK, Versioned.of(new Pick(Optional.of(pod.getUUID()))));
        PICKED_AT.put(person, person.level().getGameTime());
    }

    /**
     * True when the person picked their pod within {@link #PICK_GRACE_TICKS}. One right-click on a pod sends the use of
     * the pod and then, when the client's own result passes, the use of the item, so {@link TowCableItem} must not read
     * that second use as a click on nothing.
     */
    static boolean pickedJustNow(ServerPlayer person) {
        Long at = PICKED_AT.get(person);
        return at != null && person.level().getGameTime() - at <= PICK_GRACE_TICKS;
    }

    /** Server only: forgets the person's pick. Returns false, and changes nothing, when they had none. */
    static boolean clearPick(ServerPlayer person) {
        if (pickedPodId(person).isEmpty()) {
            return false;
        }
        person.removeAttached(PICK);
        PICKED_AT.remove(person);
        return true;
    }

    /**
     * Server only: a click on nothing with the cable. Returns false, and says nothing, when there was no pick to put
     * away.
     */
    static boolean putAway(ServerPlayer person) {
        if (!clearPick(person)) {
            return false;
        }
        person.sendOverlayMessage(Component.translatable("message.deepcharter.towing.put_away"));
        return true;
    }

    /**
     * The pod the person has picked, when it is in their level and still there. A pick of a pod that is gone is
     * dropped.
     */
    private static Optional<PodEntity> picked(ServerPlayer person) {
        Optional<UUID> id = pickedPodId(person);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        // entity-query: a picked pod not loaded in the person's level reads as gone, and dropping the pick is the
        // intended outcome, since the person was told to hook a pod they can see
        if (person.level().getEntity(id.get()) instanceof PodEntity pod && !pod.isRemoved()) {
            return Optional.of(pod);
        }
        clearPick(person);
        person.sendOverlayMessage(Component.translatable("message.deepcharter.towing.lapsed"));
        return Optional.empty();
    }

    /**
     * Ends a pick that has outlived {@link TowTuning#pickTicks}, whose cable left the hands, whose person boarded a
     * pod, or whose pod is gone.
     */
    private static void lapsePicks(MinecraftServer server) {
        for (ServerPlayer person : server.getPlayerList().getPlayers()) {
            if (pickedPodId(person).isEmpty()) {
                continue;
            }
            Long pickedAt = PICKED_AT.get(person);
            boolean holding = person.getMainHandItem().is(PodRegistry.TOW_CABLE)
                    || person.getOffhandItem().is(PodRegistry.TOW_CABLE);
            if (person.isPassenger() || !holding) {
                clearPick(person);
            } else if (pickedAt == null || person.level().getGameTime() - pickedAt > TowTuning.DEFAULT.pickTicks()) {
                clearPick(person);
                person.sendOverlayMessage(Component.translatable("message.deepcharter.towing.lapsed"));
            } else {
                picked(person);
            }
        }
    }

    /** Lets a test in another package age a pick, which {@link #lapsePicks} then ends. */
    // test-seam: ages a pick so a test need not wait out TowTuning.pickTicks (30 s) in the shared server's clock
    static void agePick(ServerPlayer person, long ticks) {
        PICKED_AT.computeIfPresent(person, (key, at) -> at - ticks);
    }

    /** The UUID of the pod towing this one, whether or not it is in the world. An unreadable cable reads as none (logged once). Never throws. */
    public static Optional<UUID> towerId(PodEntity pod) {
        return Versioned.readable(pod, STATE).flatMap(State::tower);
    }

    /** True when the pod is on a cable, even if its tower is away. Safe on either side. */
    public static boolean isTowed(PodEntity pod) {
        return towerId(pod).isPresent();
    }

    /** Server only: why {@code tower} cannot tow {@code towed} now, or empty. Never throws on what is saved. */
    public static Optional<Refusal> refusal(PodEntity tower, PodEntity towed) {
        return refusal(tower, towed, TowTuning.DEFAULT);
    }

    /** As {@link #refusal(PodEntity, PodEntity)} with the tunables {@code tuning}; package-private so that a test can give a short reach. */
    static Optional<Refusal> refusal(PodEntity tower, PodEntity towed, TowTuning tuning) {
        if (tower == towed) {
            return Optional.of(Refusal.SAME_POD);
        }
        // Both are read before the test, so each unreadable pod is logged.
        boolean towerReadable = Versioned.readable(tower, STATE).isPresent();
        boolean towedReadable = Versioned.readable(towed, STATE).isPresent();
        // A written-off wreck is kept only for what cannot be read, so it says the same.
        if (!towerReadable || !towedReadable || PodEvents.WRITTEN_OFF.invoker().isWrittenOff(towed)) {
            return Optional.of(Refusal.UNREADABLE);
        }
        if (PodGrowth.holds(towed)) {
            return Optional.of(Refusal.GROWN_IN);
        }
        if (isTowed(towed)) {
            return Optional.of(Refusal.ALREADY_TOWED);
        }
        if (isTowed(tower)) {
            return Optional.of(Refusal.TOWER_IS_TOWED);
        }
        if (isTowing(towed)) {
            return Optional.of(Refusal.TOWED_TOWS);
        }
        if (isTowing(tower)) {
            return Optional.of(Refusal.ALREADY_TOWING);
        }
        if (!withinReach(tower, towed, tuning)) {
            return Optional.of(Refusal.TOO_FAR);
        }
        // A tug takes any pod at one load (#2276), so it must be no lift for one too heavy to move itself.
        if (tower.chassis().isTug()
                && !PodTether.isWrecked(towed)
                && PodLoad.of(towed).cannotClimb()) {
            return Optional.of(Refusal.TOO_HEAVY_FOR_TUG);
        }
        return Optional.empty();
    }

    /**
     * Whether the two pods are near enough to be hooked. Cheap, so a caller that asks about many pods tests it before
     * {@link #refusal}, which walks the loaded pods.
     */
    public static boolean withinReach(PodEntity tower, PodEntity towed) {
        return withinReach(tower, towed, TowTuning.DEFAULT);
    }

    private static boolean withinReach(PodEntity tower, PodEntity towed, TowTuning tuning) {
        double reach = reach(tuning);
        return tower.level() == towed.level() && tower.distanceToSqr(towed) <= reach * reach;
    }

    /**
     * Server only: puts {@code towed} on a cable from {@code tower}.
     *
     * @throws IllegalStateException if the cable cannot be fitted (see {@link #refusal}), or on the client
     */
    public static void attach(PodEntity tower, PodEntity towed) {
        requireServer(towed);
        Optional<Refusal> refusal = refusal(tower, towed);
        if (refusal.isPresent()) {
            throw new IllegalStateException(
                    "pod " + tower.getUUID() + " cannot tow pod " + towed.getUUID() + ": " + refusal.get());
        }
        Versioned.modifyOrThrow(towed, STATE, state -> new State(Optional.of(tower.getUUID())));
        note(towed);
        PodEvents.HOOKED_UP.invoker().onHookedUp(tower, towed);
    }

    /**
     * Server only: takes the cable off {@code towed}. Changes nothing when it had none. Throws on an unreadable state,
     * naming the attachment, so the saved data is never overwritten.
     */
    public static void detach(PodEntity towed) {
        requireServer(towed);
        if (Versioned.orThrow(towed, STATE).tower().isEmpty()) {
            return;
        }
        Optional<Vec3> toward = tower(towed).map(PodEntity::position);
        Versioned.modifyOrThrow(towed, STATE, state -> State.EMPTY);
        forgetLine(server(towed), towed.getUUID());
        LINES.remove(towed);
        leaveRock(towed, toward);
    }

    /** The pods on a cable from {@code tower} within its reach. Never throws. */
    public static List<PodEntity> towed(PodEntity tower) {
        return towedBy(tower, TowTuning.DEFAULT);
    }

    /**
     * Server only: every loaded pod on a cable from {@code tower}, in any level and however far behind (#2578). A tow
     * wedged where it does not fit falls out of the cable's reach, where {@link #towed} misses it, yet it is still on
     * the cable. Walks every loaded pod, so it is for a tower that goes, and for a world whose {@link TowCables} cannot
     * be read: a tick asks {@link #isTowing} and {@link #farTow}. Never throws.
     */
    private static List<PodEntity> onCable(MinecraftServer server, UUID tower) {
        List<PodEntity> found = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: every pod loaded now, on purpose: one that is not loaded is left as it is
            found.addAll(level.getEntities(
                    EntityTypeTest.forClass(PodEntity.class),
                    other -> towerId(other).filter(tower::equals).isPresent()));
        }
        return found;
    }

    /**
     * Server only: takes the cable off every pod of {@link #onCable}, before the tower leaves the world for good (a tug
     * that docks or is lost), so no pod is left on a cable to one that is gone. The line of a tow whose ground is not
     * loaded is marked as cut, and it comes off when its ground loads ({@link #isCut}). Never throws: an unreadable
     * cable is left as it is (logged once).
     */
    public static void releaseTowed(PodEntity tower) {
        requireServer(tower);
        for (PodEntity towed : onCable(server(tower), tower.getUUID())) {
            detach(towed);
        }
        TowCables.readable(server(tower))
                .ifPresent(cables -> cables.from(tower.getUUID()).forEach(cable -> cables.put(cable.asCut())));
    }

    /**
     * Server only: takes the pod with this id off its cable, for one that is given up. The line of one
     * that is not loaded is marked as cut, so its tower no longer waits for it. Never throws.
     */
    public static void letGo(MinecraftServer server, UUID towed) {
        loaded(server, towed)
                .filter(PodTowing::isTowed)
                .ifPresentOrElse(
                        PodTowing::detach,
                        () -> TowCables.readable(server)
                                .ifPresent(cables -> cables.of(towed).ifPresent(cable -> cables.put(cable.asCut()))));
    }

    /**
     * A tow that is not at its tower's heels: out of the cable's reach, or on ground that is not loaded.
     *
     * @param pod    its id
     * @param at     where it is, or was last seen
     * @param blocks how far from its tower that is
     */
    public record FarTow(UUID pod, GlobalPos at, double blocks) {
        /** Blocks back, as every line about it says it. */
        public long shownBlocks() {
            return Math.round(blocks);
        }
    }

    /**
     * Server only: whether a click of {@code person} on {@code tug} would pick it for a hook and board nobody: a tow
     * cable in hand, and nothing on the tug's own. A tug that tows is boarded, cable in hand or not.
     */
    public static boolean clickPicks(ServerPlayer person, PodEntity tug) {
        return person.getMainHandItem().is(PodRegistry.TOW_CABLE) && !isTowing(tug);
    }

    /** Server only: whether anything is on a cable from {@code tower}, wherever it is, loaded or not. Never throws. */
    public static boolean isTowing(PodEntity tower) {
        requireServer(tower);
        return !cablesFrom(server(tower), tower.getUUID()).isEmpty();
    }

    /**
     * Server only: the tow of {@code tower} in its own level that has fallen out of the cable's reach (#2578), loaded
     * or not, the farthest if there are more. It lags where it does not fit, and does not come by itself. Reads
     * {@link TowCables}, so it is cheap on a tick. Never throws.
     */
    public static Optional<FarTow> farTow(PodEntity tower) {
        requireServer(tower);
        return farTow(server(tower), tower.getUUID());
    }

    /** As {@link #farTow(PodEntity)}, for a tower that may not be loaded: from where it was last seen then. */
    public static Optional<FarTow> farTow(MinecraftServer server, UUID tower) {
        List<TowCables.Cable> cables = cablesFrom(server, tower);
        if (cables.isEmpty()) {
            return Optional.empty();
        }
        Optional<PodEntity> live = loaded(server, tower);
        Set<UUID> near = new HashSet<>();
        live.ifPresent(pod -> towed(pod).forEach(towed -> near.add(towed.getUUID())));
        return cables.stream()
                .filter(cable -> cable.at().dimension() == cable.from().dimension() && !near.contains(cable.towed()))
                .map(cable -> new FarTow(cable.towed(), cable.at(), blocks(live, loaded(server, cable.towed()), cable)))
                // One last seen at the tower's heels is only not loaded yet, as just after a restart.
                .filter(tow -> tow.blocks() > reach()
                        || (live.isPresent() && loaded(server, tow.pod()).isPresent()))
                .max(Comparator.comparingDouble(FarTow::blocks));
    }

    private static double blocks(Optional<PodEntity> tower, Optional<PodEntity> towed, TowCables.Cable cable) {
        Vec3 from = tower.map(PodEntity::position)
                .orElseGet(() -> Vec3.atBottomCenterOf(cable.from().pos()));
        Vec3 to = towed.map(PodEntity::position)
                .orElseGet(() -> Vec3.atBottomCenterOf(cable.at().pos()));
        return from.distanceTo(to);
    }

    /**
     * The cables from {@code tower}: both pods as they are now, or as they were last seen when not loaded. A line that
     * proves wrong is dropped: its pod is loaded and on another cable or none, or its ground ticks and it is not there.
     */
    private static List<TowCables.Cable> cablesFrom(MinecraftServer server, UUID tower) {
        Optional<TowCables> cables = TowCables.readable(server);
        Optional<GlobalPos> from = loaded(server, tower).map(PodTowing::placeOf);
        if (cables.isEmpty()) {
            return onCable(server, tower).stream()
                    .map(pod -> new TowCables.Cable(
                            pod.getUUID(), tower, placeOf(pod), from.orElseGet(() -> placeOf(pod)), false))
                    .toList();
        }
        List<TowCables.Cable> found = new ArrayList<>();
        for (TowCables.Cable cable : cables.get().from(tower)) {
            Optional<PodEntity> pod = loaded(server, cable.towed());
            boolean holds = pod.map(towed -> towerId(towed).equals(Optional.of(tower)))
                    .orElseGet(() -> mayLieAt(server, cable.at()));
            if (!holds) {
                cables.get().remove(cable.towed());
                continue;
            }
            TowCables.Cable now =
                    pod.map(towed -> cable.towedAt(placeOf(towed))).orElse(cable);
            found.add(from.map(now::towerAt).orElse(now));
        }
        return found;
    }

    /**
     * Whether a pod that is not loaded may lie at {@code at}: not in a level that is gone, nor on ground that ticks.
     * Ground on its way out keeps its entities a while after they have left the level, so loaded alone proves nothing.
     */
    private static boolean mayLieAt(MinecraftServer server, GlobalPos at) {
        ServerLevel level = server.getLevel(at.dimension());
        return level != null
                && !(level.isPositionEntityTicking(at.pos())
                        && level.areEntitiesLoaded(ChunkPos.containing(at.pos()).pack()));
    }

    /** Whether the pod with this id, loaded or not, is on a cable that leads to a pod. Server only. Never throws. */
    public static boolean isOnCable(MinecraftServer server, UUID towed) {
        return loaded(server, towed)
                .map(pod -> isTowed(pod) && !isCut(pod))
                .orElseGet(() -> TowCables.readable(server)
                        .flatMap(cables -> cables.of(towed))
                        .filter(cable -> !cable.cut())
                        .isPresent());
    }

    /** The line of {@code towed}, a loaded pod, to the tower it is on a cable from. */
    private static Optional<TowCables.Cable> lineOf(PodEntity towed) {
        return TowCables.readable(server(towed))
                .flatMap(cables -> cables.of(towed.getUUID()))
                .filter(cable -> towerId(towed).equals(Optional.of(cable.tower())));
    }

    /**
     * Whether {@code towed} is on a cable that leads to nothing: its line in {@link TowCables} is marked as cut, for
     * its tower went while this ground was not loaded; or it has no line, as in a world saved before the cables were
     * kept, and its tower is neither loaded nor on record ({@link PodEvents#ON_RECORD}). {@link #keepLine} frees it.
     */
    private static boolean isCut(PodEntity towed) {
        Optional<UUID> tower = towerId(towed);
        if (tower.isEmpty()) {
            return false;
        }
        MinecraftServer server = server(towed);
        return lineOf(towed)
                .map(TowCables.Cable::cut)
                .orElseGet(() -> loaded(server, tower.get()).isEmpty()
                        && !PodEvents.ON_RECORD.invoker().isOnRecord(server, tower.get()));
    }

    /** Now and then while a towed pod ticks: frees it from a cut cable, or notes where it is. */
    private static void keepLine(PodEntity towed) {
        if (towed.tickCount % NOTE_INTERVAL != 1 || towed.level().isClientSide() || !isTowed(towed)) {
            return;
        }
        if (!isCut(towed)) {
            note(towed);
        } else if (lineOf(towed).isPresent() || towed.tickCount > CUT_GRACE_TICKS) {
            detach(towed);
        }
    }

    /** Writes the line of {@code towed}, a pod on a cable, as it is now. */
    private static void note(PodEntity towed) {
        // One given up is waiting to be destroyed: no tower waits for it.
        if (PodEvents.WRITTEN_OFF.invoker().isWrittenOff(towed)) {
            return;
        }
        Optional<UUID> tower = towerId(towed);
        if (tower.isEmpty()) {
            return;
        }
        GlobalPos from = loaded(server(towed), tower.get())
                .map(PodTowing::placeOf)
                .or(() -> lineOf(towed).map(TowCables.Cable::from))
                .orElseGet(() -> placeOf(towed));
        TowCables.readable(server(towed))
                .ifPresent(cables ->
                        cables.put(new TowCables.Cable(towed.getUUID(), tower.get(), placeOf(towed), from, false)));
    }

    /** Writes the line of {@code pod} if it is on a cable that leads to a pod. A cut one is {@link #keepLine}'s. */
    private static void noteUnlessCut(PodEntity pod) {
        if (isTowed(pod) && !isCut(pod)) {
            note(pod);
        }
    }

    /** Notes on its lines where {@code tower} is now. */
    private static void noteTower(PodEntity tower) {
        TowCables.readable(server(tower))
                .ifPresent(cables ->
                        cables.from(tower.getUUID()).forEach(cable -> cables.put(cable.towerAt(placeOf(tower)))));
    }

    /** Notes where every loaded pod on a cable and every loaded tower is: at the stop nothing unloads to do it. */
    // test-seam: the server tests stop nothing, so they call what the stop does
    static void noteLoaded(MinecraftServer server) {
        TowCables.readable(server)
                .ifPresent(cables -> cables.all().forEach(cable -> {
                    loaded(server, cable.towed()).ifPresent(PodTowing::noteUnlessCut);
                    loaded(server, cable.tower()).ifPresent(PodTowing::noteTower);
                }));
    }

    private static void forgetLine(MinecraftServer server, UUID towed) {
        TowCables.readable(server).ifPresent(cables -> cables.remove(towed));
    }

    /** A pod that is gone for good is on no cable and tows nothing; one that unloads leaves word of where it is. */
    private static void onUnload(Entity entity, ServerLevel level) {
        if (!(entity instanceof PodEntity pod)) {
            return;
        }
        Entity.RemovalReason reason = pod.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) {
            forgetLine(level.getServer(), pod.getUUID());
            releaseTowed(pod);
            return;
        }
        noteTower(pod);
        noteUnlessCut(pod);
    }

    private static GlobalPos placeOf(PodEntity pod) {
        return GlobalPos.of(pod.level().dimension(), pod.blockPosition());
    }

    private static MinecraftServer server(PodEntity pod) {
        return ((ServerLevel) pod.level()).getServer();
    }

    private static Optional<PodEntity> loaded(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: asks whether the pod is loaded now; what is not is judged from TowCables and the records
            if (level.getEntity(id) instanceof PodEntity pod && !pod.isRemoved()) {
                return Optional.of(pod);
            }
        }
        return Optional.empty();
    }

    /** The tower of a towed pod, when it is in the same level and still there. */
    public static Optional<PodEntity> tower(PodEntity towed) {
        Optional<UUID> id = towerId(towed);
        // entity-query: a tower that is not loaded reads as away, the state of a cable whose tower left; the towed pod
        // then only frees itself from rock and keeps its cable
        if (id.isEmpty()
                || !(towed.level() instanceof ServerLevel level)
                || !(level.getEntity(id.get()) instanceof PodEntity tower)
                || tower.isRemoved()) {
            return Optional.empty();
        }
        return Optional.of(tower);
    }

    /** The widest chassis registered, found on first use: pods exist only after the registry is frozen. */
    private static final class Widest {
        static final Chassis CHASSIS = PodRegistry.chassis().stream()
                .max(Comparator.comparingDouble(Chassis::width))
                .orElseThrow(() -> new IllegalStateException("no pod chassis is registered"));
    }

    /** Blocks from the tower within which a cable fits: {@link TowTuning#reachFor} for the widest chassis, so a wide chassis still trails within it. */
    private static double reach(TowTuning tuning) {
        return tuning.reachFor(Widest.CHASSIS);
    }

    /** Blocks between two pods within which {@link #refusal} lets them be hooked. */
    public static double reach() {
        return reach(TowTuning.DEFAULT);
    }

    /** Whole blocks within which two pods can be hooked, as the refusal says it and the handbook teaches it. */
    public static int reachBlocks() {
        return (int) Math.floor(reach(TowTuning.DEFAULT));
    }

    /** The pods on a cable from {@code tower} that are within its reach. */
    static List<PodEntity> towedBy(PodEntity tower, TowTuning tuning) {
        // entity-query: a cable's reach round a ticking tower, and keepTowedChunksTicking holds the chunks of the pods
        // it tows entity-ticking
        return tower.level()
                .getEntitiesOfClass(
                        PodEntity.class,
                        tower.getBoundingBox().inflate(reach(tuning)),
                        other -> other != tower
                                && towerId(other)
                                        .filter(tower.getUUID()::equals)
                                        .isPresent());
    }

    /**
     * The cable's base mass and the towed pod's whole weight: its bay and its own extra mass (a rider's pack, its lining). A towed pod
     * tows nothing (the guard below, and {@link #refusal}), so its own extra mass has no tow in it and this never recurses further.
     */
    private static float towedMass(PodEntity tower) {
        if (isTowed(tower)) {
            return 0f;
        }
        float mass = 0f;
        for (PodEntity towed : towedBy(tower, TowTuning.DEFAULT)) {
            // A tug's winch takes any pod at one load, whatever it holds (#2276): no hold pins a tug to the floor.
            mass += tower.chassis().isTug()
                    ? TugTuning.DEFAULT.towLoad()
                    : TowTuning.DEFAULT.baseMass() + towed.cargoMass() + PodEvents.extraMass(towed);
        }
        return mass;
    }

    /**
     * A towed pod moves only on its own tick, and a line of 7 blocks or more leaves it in a chunk that does not tick when its tower
     * is at a chunk's edge. So the tower asks, every {@link #TICKET_INTERVAL} ticks, for the chunks of the pods it tows to tick, with
     * the ticket an ender pearl takes. It runs out on its own {@link TicketType#ENDER_PEARL} timeout, so there is nothing to release.
     */
    private static void keepTowedChunksTicking(PodEntity tower) {
        if (tower.tickCount % TICKET_INTERVAL != 0 || !(tower.level() instanceof ServerLevel level) || isTowed(tower)) {
            return;
        }
        for (PodEntity towed : towedBy(tower, TowTuning.DEFAULT)) {
            ChunkPos chunk = towed.chunkPosition();
            if (!chunk.equals(tower.chunkPosition())) {
                level.getChunkSource().addTicketWithRadius(TicketType.ENDER_PEARL, chunk, TICKET_RADIUS);
            }
        }
    }

    /**
     * Moves the towed pod as a weight on the line. Where the pod or the line to the tower is not in open space it is
     * drawn along the tower's path or along the wall ({@link #placeFor}); one that comes no nearer is stuck, and its
     * tower's crew is told. A pod below its tower in open space is the exception: the line drapes over the lip that
     * blocks it ({@link #drape}) and the pod hangs below the lip.
     *
     * <p>Every step is one that the pod could make (#2781): to an open place, and either less than a block away, which
     * no hull passes a wall in, or swept. It is {@link #STEP_REACH} at most, or as far as its tower fell in this tick.
     * The one exception is a tower that a teleporter takes away: its tow is set down beside it.
     */
    private static void follow(PodEntity towed) {
        Optional<PodEntity> found = tower(towed);
        if (found.isEmpty()) {
            LINES.remove(towed);
            if (isTowed(towed)) {
                leaveRock(towed, Optional.empty());
            }
            return;
        }
        PodEntity tower = found.get();
        TowTuning tuning = TowTuning.DEFAULT;
        Line line = LINES.computeIfAbsent(towed, pod -> new Line());
        Vec3 anchor = tower.position();
        Vec3 held = startOfTick(towed);
        double flown = line.towerStep(anchor, towed.level().getGameTime());
        double taut = tuning.trailDistance(tower, towed);
        if (flown > PATH_JUMP) {
            LINES.remove(towed);
            arriveBeside(tower, towed);
            return;
        }
        line.fit(taut, held.distanceTo(anchor), flown);
        double rope = line.length;
        line.remember(anchor, rope);
        double most = Math.max(STEP_REACH, flown);
        Vec3 eye = tower.getBoundingBox().getCenter();
        Vec3 middle = towed.getBoundingBox().getCenter().subtract(towed.position());
        // The line stays draped while the tower still does not see the pod where it was and the line reaches the lip.
        Optional<Vec3> bend = line.bend.filter(
                lip -> eye.distanceTo(lip) < rope && clear(towed, eye, lip) && !sees(towed, eye, hullAt(towed, held)));

        double slowing = line.resting ? tuning.groundFriction() : tuning.drag();
        Vec3 wanted = new Vec3(
                line.velocity.x * slowing,
                (line.velocity.y - towed.gravityPull(tuning.gravity())) * tuning.drag(),
                line.velocity.z * slowing);
        AABB box = hullAt(towed, held);
        List<VoxelShape> blocks = new ArrayList<>();
        towed.level().getBlockCollisions(towed, box.expandTowards(wanted)).forEach(blocks::add);
        List<AABB> laid = laidInto(box, blocks);
        Vec3 moved = collide(wanted, box, blocks);
        boolean floor = wanted.y < 0 && moved.y > wanted.y + EPSILON;
        line.resting = floor;
        Vec3 fallen = restOnTower(tower, towed, held.add(moved));
        Vec3 next = fallen;
        Vec3 pivot = anchor;
        double left = rope;
        if (bend.isPresent()) {
            pivot = bend.get().subtract(middle);
            left = rope - eye.distanceTo(bend.get());
        }
        next = clamp(next, pivot, left);
        Vec3 from = bend.orElse(eye);
        boolean carried = false;
        boolean follows = true;
        boolean throughStone = false;
        // A place that the tower sees but that is more than a step away is one to be drawn to, if anything lets it.
        if (!fits(towed, from, next, bend.isEmpty()) || next.distanceTo(held) > most) {
            Optional<Drape> draped = bend.isPresent() ? Optional.empty() : drape(towed, eye, middle, next, rope);
            double pull = Math.max(flown, Math.min(STEP_REACH, flown + SLIDE_REACH));
            Optional<Vec3> caught =
                    bend.isPresent() ? caughtOnLip(towed, bend.get(), pivot, left, held, next, pull) : Optional.empty();
            if (draped.isPresent()) {
                bend = Optional.of(draped.get().lip());
                pivot = bend.get().subtract(middle);
                next = draped.get().next();
            } else if (caught.isPresent()) {
                next = caught.get();
                carried = true;
            } else {
                bend = Optional.empty();
                pivot = anchor;
                Place place = placeFor(tower, towed, line, held, fallen, pull);
                next = place.at();
                follows = place.follows();
                throughStone = place.throughFormedStone();
                carried = !next.equals(fallen);
                line.resting &= !carried;
            }
        }
        if (!throughStone && next.distanceTo(held) > STEP_REACH) {
            // Far enough to pass a floor, behind a tower that falls, or further than a step: the pod is swept there.
            Vec3 reached = drawn(towed, held, next, most);
            carried |= reached.distanceToSqr(next) > EPSILON;
            next = reached;
        }
        if (!throughStone && !laid.isEmpty() && !leavesOnItsSide(box, next.subtract(held), laid)) {
            next = held;
            carried = true;
            follows = false;
        }
        if (!carried) {
            line.round.clear();
        }
        double out = follows ? 0 : next.distanceTo(anchor) - rope;
        tellStuck(tower, towed, line, out > LINE_SLACK ? OptionalDouble.of(out) : OptionalDouble.empty());
        line.bend = bend;
        line.velocity = carried ? Vec3.ZERO : withoutPullAgainstLine(moved, next.subtract(pivot));
        Vec3 dragged = next.subtract(towed.position());
        towed.setPos(next);
        if (towed.getControllingPassenger() != null) {
            // With no collision of its own the pod keeps the answer it had when it was hooked. A wreck may: its rotor
            // would fold out in the air.
            towed.setOnGround(floor && next.y <= held.y + EPSILON);
        }
        trail(towed, dragged);
        towed.setDeltaMovement(Vec3.ZERO);
        towed.resetFallDistance();
    }

    /** Where the pod was as the tick began, or where it is if it was set down elsewhere since: no pod falls so far. */
    private static Vec3 startOfTick(PodEntity towed) {
        Vec3 began = new Vec3(towed.xo, towed.yo, towed.zo);
        return began.distanceTo(towed.position()) > PATH_JUMP ? towed.position() : began;
    }

    /**
     * Sets {@code towed} down in the sight of a tower that a teleporter took away. With no open place there the cable
     * parts and the pod stays where it was.
     */
    private static void arriveBeside(PodEntity tower, PodEntity towed) {
        Optional<Vec3> spot = trailSpot((ServerLevel) tower.level(), tower, towed);
        if (spot.isEmpty()) {
            // Where it was: with no collision of its own while towed, it has just fallen into its floor.
            towed.setPos(startOfTick(towed));
            part(tower, towed);
            return;
        }
        towed.setPos(spot.get());
        towed.setDeltaMovement(Vec3.ZERO);
        towed.resetFallDistance();
    }

    /**
     * Takes the cable off {@code towed}, which had no room to come along, and tells those aboard both pods where it is.
     */
    private static void part(PodEntity tower, PodEntity towed) {
        detach(towed);
        BlockPos at = towed.blockPosition();
        for (PodEntity pod : List.of(tower, towed)) {
            for (Entity rider : pod.getPassengers()) {
                if (rider instanceof ServerPlayer crew) {
                    Component left = Component.translatable(
                            "message.deepcharter.towing.parted", at.getX(), at.getY(), at.getZ());
                    // action-bar: message.deepcharter.towing.parted
                    crew.sendOverlayMessage(left);
                    // The bar is gone in seconds, and nothing else says where the pod is.
                    crew.sendSystemMessage(left);
                    SoundPackets.playTo(crew, DeepSound.UI_REFUSED, SoundSource.NEUTRAL);
                }
            }
        }
    }

    /** The boxes of {@code blocks} that {@code hull} is in already. */
    private static List<AABB> laidInto(AABB hull, List<VoxelShape> blocks) {
        List<AABB> laid = new ArrayList<>();
        AABB inside = hull.deflate(EPSILON);
        for (VoxelShape block : blocks) {
            if (block.bounds().intersects(inside)) {
                block.toAabbs().stream().filter(inside::intersects).forEach(laid::add);
            }
        }
        return laid;
    }

    /**
     * Whether {@code move} takes {@code hull} no deeper into any block that is {@code laid} into it: a wall holds a pod
     * on the side its middle is on, across the way it is in it least, however thin the wall is.
     */
    private static boolean leavesOnItsSide(AABB hull, Vec3 move, List<AABB> laid) {
        for (AABB block : laid) {
            double least = Double.POSITIVE_INFINITY;
            double deeper = 0;
            for (Direction.Axis axis : Direction.Axis.VALUES) {
                boolean above = hull.getCenter().get(axis) >= block.getCenter().get(axis);
                double depth = above ? block.max(axis) - hull.min(axis) : hull.max(axis) - block.min(axis);
                if (depth < least) {
                    least = depth;
                    deeper = above ? -move.get(axis) : move.get(axis);
                }
            }
            if (deeper > EPSILON) {
                return false;
            }
        }
        return true;
    }

    /** Where a pod goes that does not fit where it swings to, and whether that keeps it on its line. */
    private record Place(Vec3 at, boolean follows, boolean throughFormedStone) {
        Place(Vec3 at, boolean follows) {
            this(at, follows, false);
        }
    }

    /**
     * Where a pod goes that its line cannot reach straight, {@code fallen} from {@code held} in this tick: the line
     * lies along the tower's path, so the pod is drawn along that path, {@code pull} at most and through no rock.
     *
     * <ol>
     *   <li>One whose middle the tower sees swings on, along the wall that its hull lies against.
     *   <li>While the path is shorter than the line, the rest of the line is slack, and the pod is free on it.
     *   <li>Else it goes to its place on the path, or to the open one {@link #beside} it, round an edge in its way
     *       ({@link #roundTheEdge}).
     *   <li>One that no such place can be reached from is drawn along the wall as far as the wall lets it. If that does
     *       not keep it on its line, it does not follow.
     * </ol>
     */
    private static Place placeFor(PodEntity tower, PodEntity towed, Line line, Vec3 held, Vec3 fallen, double pull) {
        Vec3 anchor = tower.position();
        if (clear(
                towed, tower.getBoundingBox().getCenter(), hullAt(towed, fallen).getCenter())) {
            Vec3 at = alongTheWall(towed, anchor, held, fallen, line.length, pull);
            if (at.distanceTo(anchor) <= line.length + LINE_SLACK) {
                line.round.clear();
                return new Place(at, true);
            }
        }
        double slack = line.length - line.pathLength(anchor);
        List<Vec3> path = line.pathPoints(anchor, line.length);
        if (slack > 0 && fallen.distanceTo(path.getLast()) <= slack && openAt(towed.level(), towed, fallen)) {
            line.round.clear();
            return new Place(fallen, true);
        }
        if (!line.round.isEmpty()) {
            Vec3 at = drawnRound(towed, held, line.round, pull);
            if (at.distanceTo(held) > PULL_LEAST) {
                // It follows once it is past the edge: one that goes round and round is stuck.
                return new Place(at, false);
            }
            line.round.clear();
        }
        List<Vec3> places = new ArrayList<>();
        for (Vec3 point : path) {
            Optional<Vec3> open = besideOrOn(tower, towed, point);
            if (open.isEmpty()) {
                continue;
            }
            Vec3 place = open.get();
            places.add(place);
            if (!clear(
                    towed, hullAt(towed, place).getCenter(), hullAt(towed, held).getCenter())) {
                continue;
            }
            double far = held.distanceTo(place);
            double due = Math.min(pull, slack > 0 ? far - slack : far);
            Vec3 at = drawn(towed, held, place, due);
            double nearer = far - at.distanceTo(place);
            if (due <= 0 || nearer > PULL_LEAST) {
                // One that only trembles against the rock does not follow.
                return new Place(at, at.distanceTo(held) >= Math.min(due, NEARER_LEAST) - EPSILON);
            }
        }
        if (line.stoneWait > 0) {
            line.stoneWait--;
        } else {
            Optional<Vec3> beyond = beyondFormedStone(towed, held, places);
            if (beyond.isPresent()) {
                return new Place(beyond.get(), true, true);
            }
            line.stoneWait = STONE_WAIT;
        }
        if (line.edgeWait > 0) {
            line.edgeWait--;
        } else if (!places.isEmpty() && !roundTheEdge(towed, held, places.getFirst(), line.round)) {
            line.edgeWait = EDGE_WAIT;
        }
        if (!line.round.isEmpty()) {
            return new Place(drawnRound(towed, held, line.round, pull), false);
        }
        Vec3 slid = alongTheWall(towed, anchor, held, fallen, line.length, Math.min(pull, SLIDE_REACH));
        boolean follows = anchor.distanceTo(slid) <= line.length + SLIDE_SLACK
                && fits(towed, tower.getBoundingBox().getCenter(), slid, true);
        return new Place(slid, follows);
    }

    /**
     * Whether {@code block} is stone that lava and water make where they meet. The layers' own rock is
     * never such a block. The floor and rubble of a collapsed gallery (StructureKind.GALLERY) are cobblestone, and count
     * too, as does a block that a player placed.
     */
    private static boolean isFormedStone(Block block) {
        return block == Blocks.STONE || block == Blocks.COBBLESTONE || block == Blocks.OBSIDIAN;
    }

    /**
     * The first of the open {@code places} on or beside the path that a pod held by nothing but {@link #isFormedStone}
     * goes to at once, {@link #LEAP_REACH} at most, through that stone: the one exception to a tow that passes no
     * block. In layer 4 lava and water close a fresh shaft behind every pod and keep closing it, so no crew could
     * clear it. Goes with #2799, when a climbing pod pushes through.
     */
    private static Optional<Vec3> beyondFormedStone(PodEntity towed, Vec3 held, List<Vec3> places) {
        // One look for such stone at the hull first, for the way is dear to look over.
        if (solid(towed, hullAt(towed, held).inflate(1)).values().stream().noneMatch(PodTowing::isFormedStone)) {
            return Optional.empty();
        }
        return places.stream()
                .filter(place -> onlyFormedStoneTo(towed, held, place))
                .findFirst();
    }

    /**
     * Whether formed stone, and nothing else, stands in the way of the hull from {@code held} to {@code to}: along the
     * three axes one after another, in any order, which takes it round a bend from a tunnel into a shaft.
     */
    private static boolean onlyFormedStoneTo(PodEntity towed, Vec3 held, Vec3 to) {
        Vec3 way = to.subtract(held);
        if (way.length() > LEAP_REACH) {
            return false;
        }
        for (List<Direction.Axis> order : AXIS_ORDERS) {
            AABB box = hullAt(towed, held);
            Map<BlockPos, Block> met = new HashMap<>();
            for (Direction.Axis axis : order) {
                Vec3 leg = Vec3.ZERO.with(axis, way.get(axis));
                met.putAll(solid(towed, box.expandTowards(leg)));
                box = box.move(leg);
            }
            if (!met.isEmpty() && met.values().stream().allMatch(PodTowing::isFormedStone)) {
                return true;
            }
        }
        return false;
    }

    /** What the crew of a tower reads whose tow, a pod of {@code chassis}, is in too narrow a way: the one it needs. */
    public static Component stuckLine(Chassis chassis) {
        return chassis.boreWidth() == 1
                ? Component.translatable("message.deepcharter.towing.stuck_one_wide", chassis.boreHeight())
                : Component.translatable("message.deepcharter.towing.stuck", chassis.boreWidth(), chassis.boreHeight());
    }

    /**
     * Says to those aboard {@code tower} that its tow is stuck, and what way it needs; again every {@link
     * TowTuning#stuckRepeatTicks} while it is; and with a chime the first time. {@code out} is how far past its line
     * the pod is, if it does not follow. It is stuck when it has come no nearer in {@link TowTuning#stuckTicks}, moving
     * or not: one dragged along a wall while its tower flies off is, and one that comes round a corner is not. Said
     * sooner when the cable is about to run out. A tow that has followed for {@link #FREE_TICKS} is a new case. Only
     * within the cable's reach: past it the objective line says where the tow is ({@link #farTow}).
     */
    private static void tellStuck(PodEntity tower, PodEntity towed, Line line, OptionalDouble out) {
        if (out.isEmpty()) {
            line.outs.clear();
            if (++line.freeTicks >= FREE_TICKS) {
                line.sayStuckAt = 0;
                line.chimed = false;
                line.cause = null;
            }
            return;
        }
        line.freeTicks = 0;
        // A pilot on the way back to their tow is not told at the end of the cable.
        boolean nearer = !line.outs.isEmpty() && out.getAsDouble() < line.outs.getLast();
        line.outs.addLast(out.getAsDouble());
        boolean stuck = false;
        if (line.outs.size() > TowTuning.DEFAULT.stuckTicks()) {
            // One dragged at its tower's own speed lags a little, always the same, and is not left behind.
            stuck = out.getAsDouble() > Math.max(SLIDE_SLACK, line.outs.removeFirst() - NEARER_LEAST);
        }
        long now = tower.level().getGameTime();
        // For the widest pods this is where the line is taut: one tick out of it speaks, for in two the cable is out.
        boolean lastCall = !nearer && tower.distanceTo(towed) >= reach() - TowTuning.DEFAULT.reachSpare();
        if (now < line.sayStuckAt || !withinReach(tower, towed) || !(stuck || lastCall)) {
            return;
        }
        boolean chime = !line.chimed;
        if (line.cause != null && line.cause.outdated(towed.level())) {
            line.cause = null;
        }
        for (Entity rider : tower.getPassengers()) {
            if (rider instanceof ServerPlayer crew) {
                if (line.cause == null) {
                    line.cause = causeOf(tower, towed, line);
                }
                // action-bar: message.deepcharter.towing.stuck message.deepcharter.towing.stuck_one_wide
                // action-bar: message.deepcharter.towing.stuck_on
                // action-bar: message.deepcharter.towing.stuck_on_lava message.deepcharter.towing.stuck_low
                crew.sendOverlayMessage(line.cause.line());
                if (chime) {
                    SoundPackets.playTo(crew, DeepSound.UI_REFUSED, SoundSource.NEUTRAL);
                }
                // Only once somebody has read it: an empty tower owes both to whoever boards it.
                line.sayStuckAt = now + TowTuning.DEFAULT.stuckRepeatTicks();
                line.chimed = true;
            }
        }
    }

    /**
     * What to tell the crew of a stuck tow: the block that stands in its way and that clearing it is enough, or, where
     * the tower's way itself is too narrow, what way it needs, and that a row is all it takes where a row is.
     */
    private static Cause causeOf(PodEntity tower, PodEntity towed, Line line) {
        Map<BlockPos, Block> inTheWay =
                inTheWay(tower, towed, line, Math.max(towed.getBbWidth(), towed.getBbHeight()) + CAUSE_STRETCH);
        int top = Mth.floor(hullAt(towed, startOfTick(towed)).maxY - EPSILON);
        if (inTheWay.size() > CAUSE_BLOCKS && inTheWay.keySet().stream().allMatch(at -> at.getY() == top)) {
            return Cause.unnamed(Component.translatable("message.deepcharter.towing.stuck_low"));
        }
        if (inTheWay.isEmpty() || inTheWay.size() > CAUSE_BLOCKS) {
            return Cause.unnamed(stuckLine(towed.chassis()));
        }
        Set<Block> kinds = new HashSet<>(inTheWay.values());
        boolean lava = lavaAt(towed.level(), inTheWay.keySet());
        Component told = Component.translatable(
                lava ? "message.deepcharter.towing.stuck_on_lava" : "message.deepcharter.towing.stuck_on",
                kinds.size() == 1
                        ? kinds.iterator().next().getName()
                        : Component.translatable("message.deepcharter.towing.rubble"));
        return new Cause(told, Map.copyOf(inTheWay), lava);
    }

    /** The index of the point of {@code path} nearest to {@code to}. */
    private static int nearest(List<Vec3> path, Vec3 to) {
        int at = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).distanceToSqr(to) < path.get(at).distanceToSqr(to)) {
                at = i;
            }
        }
        return at;
    }

    /**
     * Whether lava stands at one of {@code blocks}: it runs in as soon as that is broken, or makes it anew with water.
     */
    private static boolean lavaAt(Level level, Set<BlockPos> blocks) {
        return blocks.stream()
                .flatMap(at -> Direction.stream().map(at::relative))
                .anyMatch(at -> level.getFluidState(at).is(FluidTags.LAVA));
    }

    /**
     * The blocks that the pod's hull would meet on the next {@code stretch} of its tower's path. The tower may have
     * flown beside the middle of the way, so at each point the hull stands where it meets the fewest, of the places
     * that still cover the tower's.
     */
    private static Map<BlockPos, Block> inTheWay(PodEntity tower, PodEntity towed, Line line, double stretch) {
        List<Vec3> path = new ArrayList<>(line.path);
        // Not where it is now: it has just fallen into its floor, with no collision of its own.
        Vec3 from = startOfTick(towed);
        int at = nearest(path, from);
        Map<BlockPos, Block> found = new HashMap<>();
        double left = stretch;
        double aside = Math.max(0, towed.getBbWidth() - tower.getBbWidth()) / 2;
        for (int i = at; i >= 0 && left > 0; i--) {
            Vec3 point = path.get(i);
            Map<BlockPos, Block> fewest = null;
            for (double x : new double[] {0, -aside, aside, from.x - point.x}) {
                for (double z : new double[] {0, -aside, aside, from.z - point.z}) {
                    if (Math.abs(x) > aside + EPSILON || Math.abs(z) > aside + EPSILON) {
                        continue;
                    }
                    Map<BlockPos, Block> met = solid(towed, hullAt(towed, point.add(x, 0, z)));
                    fewest = fewest == null || weight(met) < weight(fewest) ? met : fewest;
                }
            }
            if (fewest != null) {
                found.putAll(fewest);
            }
            left -= i > 0 ? point.distanceTo(path.get(i - 1)) : 0;
        }
        return found;
    }

    /** How much {@code met} holds a hull: rock and the like count before any stone that lava and water left. */
    private static int weight(Map<BlockPos, Block> met) {
        int held = 0;
        for (Block block : met.values()) {
            held += isFormedStone(block) ? 1 : 1000;
        }
        return held;
    }

    /** The blocks with a collision shape that {@code hull} meets, by place. */
    private static Map<BlockPos, Block> solid(PodEntity towed, AABB hull) {
        Map<BlockPos, Block> met = new HashMap<>();
        for (VoxelShape shape : towed.level().getBlockCollisions(towed, hull)) {
            BlockPos at = BlockPos.containing(shape.bounds().getCenter());
            met.put(at, towed.level().getBlockState(at).getBlock());
        }
        return met;
    }

    /**
     * Turns a towed pod toward the way the line drags it, as a trailer follows its tower. The server steers the pod's
     * yaw now (ADR 0095) and nothing else turns a pod no one pilots, so without this it would be dragged at the yaw it
     * was left with.
     */
    private static void trail(PodEntity towed, Vec3 dragged) {
        if (dragged.x * dragged.x + dragged.z * dragged.z < TRAIL_MIN_DRAG * TRAIL_MIN_DRAG) {
            return;
        }
        float heading = (float) (Mth.atan2(-dragged.x, dragged.z) * Mth.RAD_TO_DEG);
        towed.setYRot(Mth.wrapDegrees(Mth.approachDegrees(towed.getYRot(), heading, TRAIL_TURN_DEGREES)));
    }

    /**
     * Where a pod hanging from a lip goes when its swing would carry it into rock, as in under the ledge it hangs from: down the
     * line it hangs on if the way is open, else nowhere. The line is caught on the lip and the pod keeps to the side it is on.
     * As its tower leaves and the line over the lip runs out, the pod is hauled up to the lip, {@code pull} at most.
     */
    private static Optional<Vec3> caughtOnLip(
            PodEntity towed, Vec3 lip, Vec3 pivot, double left, Vec3 held, Vec3 next, double pull) {
        Vec3 down = new Vec3(held.x, next.y, held.z);
        if (pivot.distanceTo(down) <= left + LINE_SLACK && fits(towed, lip, down, false)) {
            return Optional.of(down);
        }
        double far = pivot.distanceTo(held);
        if (far <= left + LINE_SLACK) {
            return fits(towed, lip, held, false) ? Optional.of(held) : Optional.empty();
        }
        Vec3 hauled = drawn(towed, held, pivot, Math.min(pull, far - left));
        return far - pivot.distanceTo(hauled) > PULL_LEAST && fits(towed, lip, hauled, false)
                ? Optional.of(hauled)
                : Optional.empty();
    }

    /** {@code at} brought back onto the sphere of radius {@code rope} about {@code centre} if it lies outside it. */
    private static Vec3 clamp(Vec3 at, Vec3 centre, double rope) {
        Vec3 out = at.subtract(centre);
        return out.lengthSqr() > rope * rope ? centre.add(out.normalize().scale(rope)) : at;
    }

    /** A line bent over a lip: where it bends, in the same space as the pod's middle, and where the pod then is. */
    private record Drape(Vec3 lip, Vec3 next) {}

    /**
     * Drapes the line over the edge that blocks it, for a pod below its tower and in open space: of the corners of the block the
     * line from {@code eye} (the tower's centre) to the pod at {@code next} runs into, the nearest one both see. The pod then hangs
     * on what is left of the line. Empty where no corner serves, as in a bend of rock the pod must follow the path round.
     */
    private static Optional<Drape> drape(PodEntity towed, Vec3 eye, Vec3 middle, Vec3 next, double rope) {
        Vec3 podMiddle = next.add(middle);
        AABB hull = hullAt(towed, next);
        if (podMiddle.y > eye.y - DRAPE_MIN_DROP || !inOpenSpace(towed.level(), towed, hull.inflate(DRAPE_ROOM))) {
            return Optional.empty();
        }
        Optional<BlockHitResult> hit = blocker(towed, eye, hull);
        if (hit.isEmpty()) {
            return Optional.empty();
        }
        Vec3 centre = Vec3.atCenterOf(hit.get().getBlockPos());
        List<Vec3> lips = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Vec3 corner = centre.add((i & 1) - 0.5, ((i >> 1) & 1) - 0.5, ((i >> 2) & 1) - 0.5);
            lips.add(corner.add(corner.subtract(centre).scale(DRAPE_CLEARANCE)));
        }
        lips.sort(Comparator.comparingDouble(lip -> eye.distanceTo(lip) + lip.distanceTo(podMiddle)));
        for (Vec3 lip : lips) {
            double left = rope - eye.distanceTo(lip);
            if (left <= 0 || !clear(towed, eye, lip)) {
                continue;
            }
            Vec3 hung = clamp(podMiddle, lip, left).subtract(middle);
            if (fits(towed, lip, hung, false)) {
                return Optional.of(new Drape(lip, hung));
            }
        }
        return Optional.empty();
    }

    /** {@code pod}'s box when it stands at {@code spot}. */
    private static AABB hullAt(PodEntity pod, Vec3 spot) {
        return pod.getBoundingBox().move(spot.subtract(pod.position()));
    }

    /**
     * Where a pod comes to that a line {@code length} long pulls from {@code held} straight toward {@code anchor}, with
     * a wall in the way: along the wall, on to where the line is long enough again, {@code pull} at most.
     */
    private static Vec3 alongTheWall(PodEntity towed, Vec3 anchor, Vec3 held, Vec3 fallen, double length, double pull) {
        Vec3 slid = drawn(towed, held, clamp(fallen, anchor, length), pull);
        double over = slid.distanceTo(anchor) - length;
        // The wall took the part of the pull across it: along it the pod has further to go.
        return over > LINE_SLACK ? drawn(towed, held, anchor, Math.min(pull, slid.distanceTo(held) + 2 * over)) : slid;
    }

    /**
     * Where a pod at {@code held} comes to on its way {@code round} an edge, {@code pull} at most. A place that it
     * reaches is done with at once: a pod that waited there a tick would sink back behind the edge.
     */
    private static Vec3 drawnRound(PodEntity towed, Vec3 held, ArrayDeque<Vec3> round, double pull) {
        Vec3 by = round.getFirst();
        Vec3 at = drawn(towed, held, by, pull);
        if (at.distanceToSqr(by) < EPSILON) {
            round.removeFirst();
        }
        return at;
    }

    /**
     * Finds a way for a pod at {@code held} round an edge that holds it back from {@code goal}: a step, a pillar or a
     * corner that its hull is caught on by less than {@link #EDGE_REACH}. Up is tried first, then the two sides, then
     * down, and the least move aside from which the way on is open and {@code goal} is in sight wins. Puts that place
     * and the one beyond the edge in {@code round}. Both are swept to, so no wall is ever passed.
     */
    private static boolean roundTheEdge(PodEntity towed, Vec3 held, Vec3 goal, ArrayDeque<Vec3> round) {
        Vec3 whole = goal.subtract(held);
        Direction.Axis along = Direction.getApproximateNearest(whole).getAxis();
        Vec3 on = Vec3.ZERO.with(along, Math.copySign(EDGE_PASSED, whole.get(along)));
        Vec3 middle = towed.getBoundingBox().getCenter().subtract(towed.position());
        double[] open = new double[EDGE_WAYS.length];
        List<VoxelShape> blocks = new ArrayList<>();
        AABB box = hullAt(towed, held);
        towed.level().getBlockCollisions(towed, box.inflate(EDGE_REACH)).forEach(blocks::add);
        for (int i = 0; i < EDGE_WAYS.length; i++) {
            Direction way = EDGE_WAYS[i];
            double far = way.getAxis() == along
                    ? 0
                    : EDGE_REACH * way.getAxisDirection().getStep();
            open[i] = Math.abs(Shapes.collide(way.getAxis(), box, blocks, far));
        }
        for (double aside = OPEN_STEP; aside <= EDGE_REACH; aside += OPEN_STEP) {
            for (int i = 0; i < EDGE_WAYS.length; i++) {
                Vec3 at = held.add(EDGE_WAYS[i].getUnitVec3().scale(Math.min(aside, open[i])));
                if (aside - open[i] < OPEN_STEP
                        && Math.abs(Shapes.collide(along, hullAt(towed, at), blocks, on.get(along)))
                                >= EDGE_PASSED - EPSILON
                        && clear(towed, goal.add(middle), at.add(on).add(middle))) {
                    round.add(at);
                    round.add(at.add(on));
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Where the towed pod comes to when it is drawn from {@code held} toward {@code to}, {@code reach} at most. It is
     * swept there, so no rock is between the two places. What a wall takes of the pull goes into the ways that are
     * open, one after another: up or down first, so that a pod comes round the corner from a tunnel into a shaft.
     */
    private static Vec3 drawn(PodEntity towed, Vec3 held, Vec3 to, double reach) {
        Vec3 whole = to.subtract(held);
        Vec3 pull = clamp(to, held, reach).subtract(held);
        AABB box = hullAt(towed, held);
        List<VoxelShape> blocks = new ArrayList<>();
        Vec3 most = new Vec3(
                Mth.clamp(whole.x, -reach, reach),
                Mth.clamp(whole.y, -reach, reach),
                Mth.clamp(whole.z, -reach, reach));
        towed.level().getBlockCollisions(towed, box.expandTowards(most)).forEach(blocks::add);
        Vec3 went = collide(pull, box, blocks);
        double spare = reach - went.length();
        if (went.distanceToSqr(pull) < EPSILON || spare < EPSILON) {
            return held.add(went);
        }
        boolean zFirst = Math.abs(whole.z) > Math.abs(whole.x);
        for (Direction.Axis axis : List.of(
                Direction.Axis.Y,
                zFirst ? Direction.Axis.Z : Direction.Axis.X,
                zFirst ? Direction.Axis.X : Direction.Axis.Z)) {
            double rest = Mth.clamp(whole.get(axis) - went.get(axis), -spare, spare);
            double more = Shapes.collide(axis, box.move(went), blocks, rest);
            went = went.with(axis, went.get(axis) + more);
            spare -= Math.abs(more);
        }
        return held.add(went);
    }

    /** The {@code point} of the path if the towed pod fits there, else the open place {@link #beside} it, if any. */
    private static Optional<Vec3> besideOrOn(PodEntity tower, PodEntity towed, Vec3 point) {
        return openAt(towed.level(), towed, point) ? Optional.of(point) : beside(tower, towed, point);
    }

    /**
     * The nearest open place for the towed pod beside {@code point} of the path, for a pod that is wider or taller than
     * its tower and so meets rock where the tower passed close to it (#2774). The room is measured from the tower's own
     * hull at that point outwards, so the pod's hull always covers the place the tower was in: it can end neither in
     * rock nor in another bore. Empty where the room is too small for the pod.
     */
    private static Optional<Vec3> beside(PodEntity tower, PodEntity towed, Vec3 point) {
        AABB hull = hullAt(towed, point);
        // Never more than the pod itself, for a tower that is taller but narrower, or wider but lower.
        AABB room = tower.getBoundingBox()
                .move(point.subtract(tower.position()))
                .deflate(ROOM_SKIN)
                .intersect(hull);
        List<VoxelShape> blocks = new ArrayList<>();
        Vec3 larger = new Vec3(
                hull.getXsize() - room.getXsize() + ROOM_SKIN,
                hull.getYsize() - room.getYsize() + ROOM_SKIN,
                hull.getZsize() - room.getZsize() + ROOM_SKIN);
        towed.level()
                .getBlockCollisions(towed, room.inflate(larger.x, larger.y, larger.z))
                .forEach(blocks::add);
        Vec3 move = Vec3.ZERO;
        for (Direction.Axis axis : GROWTH) {
            double low = room.min(axis) + Shapes.collide(axis, room, blocks, -larger.get(axis)) + ROOM_SKIN;
            double high = room.max(axis) + Shapes.collide(axis, room, blocks, larger.get(axis)) - ROOM_SKIN;
            double shift = Math.max(low - hull.min(axis), Math.min(0, high - hull.max(axis)));
            if (hull.max(axis) + shift > high) {
                return Optional.empty();
            }
            move = move.with(axis, shift);
            room = spanning(room, hull.move(Vec3.ZERO.with(axis, shift)), axis);
        }
        Vec3 at = point.add(move);
        return openAt(towed.level(), towed, at) ? Optional.of(at) : Optional.empty();
    }

    /** {@code box} with the extent of {@code other} along {@code axis}. */
    private static AABB spanning(AABB box, AABB other, Direction.Axis axis) {
        return switch (axis) {
            case X -> new AABB(other.minX, box.minY, box.minZ, other.maxX, box.maxY, box.maxZ);
            case Y -> new AABB(box.minX, other.minY, box.minZ, box.maxX, other.maxY, box.maxZ);
            case Z -> new AABB(box.minX, box.minY, other.minZ, box.maxX, box.maxY, other.maxZ);
        };
    }

    /** How far {@code box} moves along {@code move} before the {@code blocks}, one axis at a time as a pod does: up or down first, then the longer of the two horizontal ones. */
    private static Vec3 collide(Vec3 move, AABB box, List<VoxelShape> blocks) {
        double y = Shapes.collide(Direction.Axis.Y, box, blocks, move.y);
        box = box.move(0, y, 0);
        boolean zFirst = Math.abs(move.z) > Math.abs(move.x);
        double x = zFirst ? 0 : Shapes.collide(Direction.Axis.X, box, blocks, move.x);
        box = box.move(x, 0, 0);
        double z = Shapes.collide(Direction.Axis.Z, box, blocks, move.z);
        if (zFirst) {
            box = box.move(0, 0, z);
            x = Shapes.collide(Direction.Axis.X, box, blocks, move.x);
        }
        return new Vec3(x, y, z);
    }

    /** {@code speed} less the part of it that points away from the tower along {@code line}, which the line takes up. The pull of the line gives the pod no speed of its own. */
    private static Vec3 withoutPullAgainstLine(Vec3 speed, Vec3 line) {
        double length = line.length();
        if (length < EPSILON) {
            return speed;
        }
        Vec3 along = line.scale(1.0 / length);
        return speed.subtract(along.scale(Math.max(0.0, speed.dot(along))));
    }

    /** Lifts {@code at} onto the roof of the tower when the towed pod is falling on it, so a pod that drops down a shaft the tower is drilling rests on the tower and not in it. */
    private static Vec3 restOnTower(PodEntity tower, PodEntity towed, Vec3 at) {
        AABB roof = tower.getBoundingBox();
        AABB box = hullAt(towed, at);
        boolean above = box.minY >= roof.getCenter().y && box.minY < roof.maxY;
        return above && box.intersects(roof) ? new Vec3(at.x, roof.maxY, at.z) : at;
    }

    /** True when no block meets {@code box}. Pods and other entities do not count: the towed pod and its tower overlap by design at times. */
    private static boolean inOpenSpace(Level level, PodEntity pod, AABB box) {
        return !level.getBlockCollisions(pod, box).iterator().hasNext();
    }

    /** {@link #inOpenSpace} for {@code pod}'s box moved to stand at {@code spot} in {@code level}. */
    private static boolean openAt(Level level, PodEntity pod, Vec3 spot) {
        return inOpenSpace(level, pod, hullAt(pod, spot));
    }

    /**
     * True when the towed pod's box is in open space at {@code at} and no block lies between {@code from} and the box's middle, or with
     * {@code hull} its corners too: a line from the tower is not left cutting rock by the edge of the pod's hull. A line from a lip
     * it is draped over runs to the middle only, for the hull swings in under the lip.
     */
    private static boolean fits(PodEntity towed, Vec3 from, Vec3 at, boolean hull) {
        AABB box = hullAt(towed, at);
        return inOpenSpace(towed.level(), towed, box)
                && (hull ? sees(towed, from, box) : clear(towed, from, box.getCenter()));
    }

    /**
     * True when no block lies between {@code from} and the middle of {@code box} or any of its corners. The box itself is not swept
     * along the line (#1122): a pod below its tower's floor would then be tested against the floor under the tower.
     */
    private static boolean sees(PodEntity towed, Vec3 from, AABB box) {
        return blocker(towed, from, box).isEmpty();
    }

    /** The first block on a line from {@code from} to the middle or a corner of {@code box}, if there is one. */
    private static Optional<BlockHitResult> blocker(PodEntity towed, Vec3 from, AABB box) {
        List<Vec3> ends = new ArrayList<>();
        ends.add(box.getCenter());
        for (int i = 0; i < 8; i++) {
            ends.add(new Vec3(
                    (i & 1) == 0 ? box.minX : box.maxX,
                    (i & 2) == 0 ? box.minY : box.maxY,
                    (i & 4) == 0 ? box.minZ : box.maxZ));
        }
        for (Vec3 end : ends) {
            BlockHitResult hit = clip(towed, from, end);
            if (hit.getType() == HitResult.Type.BLOCK) {
                return Optional.of(hit);
            }
        }
        return Optional.empty();
    }

    /**
     * The first block on the line from {@code from} to {@code to}. One with an end over {@link #LOOK_REACH} from the
     * pod counts as blocked: its tower may be thousands of blocks off, and a look loads every chunk it crosses.
     */
    private static BlockHitResult clip(PodEntity towed, Vec3 from, Vec3 to) {
        // From where the tick began: the chunk of that place is the one that ticks.
        Vec3 pod = startOfTick(towed);
        if (!pod.closerThan(from, LOOK_REACH) || !pod.closerThan(to, LOOK_REACH)) {
            return new BlockHitResult(to, Direction.UP, BlockPos.containing(to), false);
        }
        return towed.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, towed));
    }

    /** True when no block lies on the straight line from {@code from} to {@code to}. */
    private static boolean clear(PodEntity towed, Vec3 from, Vec3 to) {
        return clip(towed, from, to).getType() == HitResult.Type.MISS;
    }

    /**
     * If the pod's box is inside blocks, moves it to the nearest open position within a block along an axis, or else
     * along the line toward {@code toward}, or, with no line or none open on it, the nearest along an axis. A pod has
     * no block collision while towed and must not be left in rock when the cable comes off or the tower is lost. Logs
     * once and leaves the pod if there is no open space within reach. Never throws.
     */
    private static void leaveRock(PodEntity pod, Optional<Vec3> toward) {
        Level level = pod.level();
        AABB box = pod.getBoundingBox();
        if (level.noCollision(pod, box)) {
            return;
        }
        Vec3 line = toward.map(target -> target.subtract(pod.position())).orElse(Vec3.ZERO);
        // One with a wall laid into it leaves on its own side of the wall, whichever side its tower is on (#2781).
        Optional<Vec3> open = firstOpen(pod, box, List.of(OPEN_DIRECTIONS), STEP_REACH);
        if (open.isEmpty() && line.lengthSqr() >= 1e-6) {
            open = firstOpen(pod, box, List.of(line.normalize()), line.length());
        }
        open = open.or(() -> firstOpen(pod, box, List.of(OPEN_DIRECTIONS), OPEN_REACH));
        if (open.isEmpty()) {
            if (STUCK_LOGGED.add(pod)) {
                DeepCharter.LOGGER.error(
                        "Pod {} is inside blocks with no open space within {} blocks: it is left where it is",
                        pod.getUUID(),
                        OPEN_REACH);
            }
            return;
        }
        pod.setPos(pod.position().add(open.get()));
        pod.setDeltaMovement(Vec3.ZERO);
        pod.resetFallDistance();
    }

    /** The smallest move, tried in the order of {@code directions} at each distance, that puts {@code box} in open space. */
    private static Optional<Vec3> firstOpen(PodEntity pod, AABB box, List<Vec3> directions, double reach) {
        for (double distance = OPEN_STEP; distance <= reach; distance += OPEN_STEP) {
            for (Vec3 direction : directions) {
                Vec3 move = direction.scale(distance);
                if (pod.level().noCollision(pod, box.move(move))) {
                    return Optional.of(move);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * A pod that crosses a breach takes the pods it tows across too, to the same spot. A crossing inside one level (the campaign
     * world) moves nothing, and the cable alone brings the towed pod along.
     */
    private static void carryAcross(Entity entity, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        if (from == to || !(entity instanceof PodEntity tower)) {
            return;
        }
        // entity-query: the pods on this tower's cable, whose chunks keepTowedChunksTicking holds entity-ticking while
        // the tower flies
        List<? extends PodEntity> towed = from.getEntities(
                EntityTypeTest.forClass(PodEntity.class),
                pod -> towerId(pod).filter(tower.getUUID()::equals).isPresent());
        for (PodEntity pod : towed) {
            if (!pod.canTeleport(from, to)) {
                DeepCharter.LOGGER.error(
                        "Pod {} cannot cross to {} with its tower {}: it stays behind on its cable",
                        pod.getUUID(),
                        to.dimension(),
                        tower.getUUID());
                continue;
            }
            Optional<Vec3> spot = trailSpot(to, tower, pod);
            if (spot.isEmpty()) {
                part(tower, pod);
                continue;
            }
            Entity arrived = pod.teleport(new TeleportTransition(
                    to, spot.get(), Vec3.ZERO, pod.getYRot(), pod.getXRot(), TeleportTransition.DO_NOTHING));
            if (arrived == null) {
                DeepCharter.LOGGER.error(
                        "Vanilla refused to take pod {} to {} with its tower {}: it stays behind on its cable",
                        pod.getUUID(),
                        to.dimension(),
                        tower.getUUID());
                continue;
            }
            arrived.getPassengersAndSelf().forEach(crossed -> {
                crossed.resetFallDistance();
                BreachEvents.CROSSED.invoker().onCrossed(crossed, from, to, fromLayer, toLayer);
            });
        }
    }

    /**
     * Where the towed pod arrives: {@link TowTuning#trailDistance} from the tower, level with it on the side the pod was on (behind
     * the tower if it was straight above or below), or hanging straight below it. If the box does not fit there in the level it
     * arrives in, the distance shortens by {@link #ARRIVAL_STEP} until it does, down to the hulls just apart, and then the pod arrives
     * in the tower's place. In the tower's sight, never next door. Empty where the pod fits at none of these.
     */
    private static Optional<Vec3> trailSpot(ServerLevel to, PodEntity tower, PodEntity towed) {
        Vec3 side = new Vec3(towed.getX() - tower.getX(), 0, towed.getZ() - tower.getZ());
        if (side.lengthSqr() < 1e-6) {
            side = Vec3.directionFromRotation(0, tower.getYRot()).scale(-1);
        }
        side = side.normalize();
        double full = TowTuning.DEFAULT.trailDistance(tower, towed);
        double least = (tower.chassis().width() + towed.chassis().width()) / 2.0 + ARRIVAL_STEP;
        Vec3[] directions = {side, new Vec3(0, -1, 0)};
        for (double distance = full; distance >= least; distance -= ARRIVAL_STEP) {
            for (Vec3 direction : directions) {
                Vec3 spot = tower.position().add(direction.scale(distance));
                if (openAt(to, towed, spot)
                        && inSight(to, tower, hullAt(towed, spot).getCenter())) {
                    return Optional.of(spot);
                }
            }
        }
        return openAt(to, towed, tower.position()) ? Optional.of(tower.position()) : Optional.empty();
    }

    private static boolean inSight(ServerLevel level, PodEntity tower, Vec3 at) {
        return level.clip(new ClipContext(
                                tower.getBoundingBox().getCenter(),
                                at,
                                ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE,
                                tower))
                        .getType()
                == HitResult.Type.MISS;
    }

    private static InteractionResult onUse(
            Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
        if (!(entity instanceof PodEntity target)
                || !player.getItemInHand(hand).is(PodRegistry.TOW_CABLE)
                || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer person)) {
            // The client guesses a hit and the server settles it.
            return InteractionResult.SUCCESS;
        }
        if (person.isPassenger()) {
            return refuse(person, Refusal.NOT_ON_FOOT, target);
        }
        MinecraftServer server = person.level().getServer();
        if (!Charters.isReadable(server)) {
            return refuse(person, Refusal.UNREADABLE, target);
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, person.getUUID());
        List<PodEntity> under = underCrosshair(person, target);
        if (person.isShiftKeyDown()) {
            return pickNext(person, under, charter)
                    .map(refusal -> refuse(person, refusal, target))
                    .orElse(InteractionResult.SUCCESS);
        }
        // One rule over every pod under the crosshair (#1961): a plain click hooks (with a pick) or picks (without);
        // only when no pod there can be hooked or picked does it take the cable off the nearest towed one.
        Optional<PodEntity> first = picked(person);
        // A tug that already tows is boarded by a plain click, cable in hand: hook, then get in and fly (#2204). The
        // cable comes off by a click on the towed pod.
        if (first.isEmpty() && target.chassis().isTug() && isTowing(target)) {
            return InteractionResult.PASS;
        }
        Optional<Refusal> refused =
                first.isEmpty() ? pickNext(person, under, charter) : hookSecond(person, first.get(), under, charter);
        if (refused.isEmpty()) {
            return InteractionResult.SUCCESS;
        }
        List<PodEntity> towed = under.stream().filter(PodTowing::isTowed).toList();
        if (towed.isEmpty()) {
            // The pod the refusal is about: the one aimed at that is not the picked one.
            PodEntity aimed = under.stream()
                    .filter(pod -> first.filter(pod::equals).isEmpty())
                    .findFirst()
                    .orElse(target);
            return refuse(person, refused.get(), aimed);
        }
        Optional<PodEntity> freed =
                towed.stream().filter(pod -> mayFree(pod, charter)).findFirst();
        if (freed.isEmpty()) {
            return refuse(person, Refusal.NOT_ALLOWED_TO_FREE, target);
        }
        clearPick(person);
        detach(freed.get());
        person.sendOverlayMessage(Component.translatable("message.deepcharter.towing.detached"));
        return InteractionResult.SUCCESS;
    }

    /**
     * The pods under the person's crosshair, nearest first, so that two pods that overlap (one parked on or through
     * the other) are both on offer (#1961). The ray is the person's look as the server has it, out to their reach and
     * stopped by the first block. The client's own hit, {@code clicked}, is first when the server's ray misses it (a
     * look the server has not caught up with): the ray is trusted only where it agrees with the click.
     */
    public static List<PodEntity> underCrosshair(ServerPlayer person, PodEntity clicked) {
        Vec3 eye = person.getEyePosition();
        Vec3 end = eye.add(person.getViewVector(1f).scale(person.entityInteractionRange()));
        BlockHitResult block = person.level()
                .clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, person));
        if (block.getType() != HitResult.Type.MISS) {
            end = block.getLocation();
        }
        Map<PodEntity, Double> along = new HashMap<>();
        // entity-query: the reach of the acting player's own crosshair, which is loaded wherever they stand
        for (PodEntity pod : person.level()
                .getEntitiesOfClass(PodEntity.class, new AABB(eye, end).inflate(1.0), pod -> !pod.isRemoved())) {
            AABB box = pod.getBoundingBox().inflate(pod.getPickRadius());
            Optional<Vec3> at = box.contains(eye) ? Optional.of(eye) : box.clip(eye, end);
            at.ifPresent(point -> along.put(pod, eye.distanceToSqr(point)));
        }
        if (!along.containsKey(clicked)) {
            return List.of(clicked);
        }
        return along.keySet().stream()
                // By UUID on a tie, so pods parked exactly through each other cycle in one order.
                .sorted(Comparator.<PodEntity>comparingDouble(along::get).thenComparing(PodEntity::getUUID))
                .toList();
    }

    /** Why {@code pod} cannot be picked as the pod that tows, or empty. */
    private static Optional<Refusal> towerRefusal(PodEntity pod, Optional<Charter> charter) {
        if (Versioned.readable(pod, STATE).isEmpty()) {
            return Optional.of(Refusal.UNREADABLE);
        }
        if (!PodComponents.mayAccess(pod, charter)) {
            return Optional.of(Refusal.NOT_ALLOWED_TO_TOW);
        }
        if (PodTether.isWrecked(pod)) {
            return Optional.of(Refusal.TOWER_IS_WRECK);
        }
        if (isTowed(pod)) {
            return Optional.of(Refusal.TOWER_IS_TOWED);
        }
        if (isTowing(pod)) {
            return Optional.of(Refusal.ALREADY_TOWING);
        }
        return Optional.empty();
    }

    /**
     * The first click, or a sneak-click to switch: picks, of the pods {@code under} the crosshair that may tow, the one
     * after the pod picked now, or the nearest when the pick is not among them. With none that may tow, returns why the
     * nearest cannot, for the caller to say, and keeps the pick as it is.
     */
    private static Optional<Refusal> pickNext(ServerPlayer person, List<PodEntity> under, Optional<Charter> charter) {
        List<PodEntity> towers = under.stream()
                .filter(pod -> towerRefusal(pod, charter).isEmpty())
                .toList();
        if (towers.isEmpty()) {
            return towerRefusal(under.getFirst(), charter);
        }
        int at = pickedPodId(person).map(id -> indexOf(towers, id)).orElse(-1);
        PodEntity next = towers.get((at + 1) % towers.size());
        pick(person, next);
        String key = towers.size() > 1 ? "picked_more" : "picked";
        // action-bar: message.deepcharter.towing.picked message.deepcharter.towing.picked_more
        person.sendOverlayMessage(Component.translatable("message.deepcharter.towing." + key, nameOf(next)));
        return Optional.empty();
    }

    private static int indexOf(List<PodEntity> pods, UUID id) {
        for (int i = 0; i < pods.size(); i++) {
            if (pods.get(i).getUUID().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The second click: hooks to the pod picked first the nearest pod {@code under} the crosshair, other than it, that
     * it may tow, so a click on two stacked pods hooks the one not picked. With none, returns why the nearest cannot
     * be towed. A refusal keeps the pick.
     */
    private static Optional<Refusal> hookSecond(
            ServerPlayer person, PodEntity tower, List<PodEntity> under, Optional<Charter> charter) {
        List<PodEntity> others = under.stream().filter(pod -> pod != tower).toList();
        if (others.isEmpty()) {
            return Optional.of(Refusal.SAME_POD);
        }
        Optional<PodEntity> target = others.stream()
                .filter(pod -> hookRefusal(tower, pod, charter).isEmpty())
                .findFirst();
        if (target.isEmpty()) {
            return hookRefusal(tower, others.getFirst(), charter);
        }
        PodEntity towed = target.get();
        attach(tower, towed);
        clearPick(person);
        person.sendOverlayMessage(Component.translatable("message.deepcharter.towing.attached", nameOf(towed)));
        tell(tower, "towing_now");
        tell(towed, "being_towed");
        return Optional.empty();
    }

    /** Why the person cannot hook {@code towed} to {@code tower}, or empty. */
    private static Optional<Refusal> hookRefusal(PodEntity tower, PodEntity towed, Optional<Charter> charter) {
        if (!PodComponents.mayAccess(towed, charter)) {
            return Optional.of(Refusal.NOT_ALLOWED_TO_TOW);
        }
        if (PodTether.isWrecked(tower)) {
            return Optional.of(Refusal.TOWER_IS_WRECK);
        }
        return refusal(tower, towed);
    }

    /**
     * What a message calls {@code pod}: its serial and its paint, as the pod terminals name it (#1601), so a person
     * tells two pods apart by more than colour. A wreck wears no paint, and an unregistered pod has no serial.
     */
    public static Component nameOf(PodEntity pod) {
        Optional<String> serial = PodComponents.registration(pod).map(PodComponents.Registration::serial);
        if (serial.isEmpty()) {
            return Component.translatable("message.deepcharter.towing.pod_unregistered");
        }
        String shown = serial.get().toUpperCase(Locale.ROOT);
        Optional<HullPaint> paint = PodTether.isWrecked(pod) ? Optional.empty() : PodCoat.paintOf(pod);
        return paint.<Component>map(worn -> Component.translatable(
                        "message.deepcharter.towing.pod_painted", shown, Component.translatable(worn.nameKey())))
                .orElseGet(() -> Component.literal(shown));
    }

    private static InteractionResult refuse(ServerPlayer person, Refusal refusal, PodEntity towed) {
        // action-bar: message.deepcharter.towing.refused.*
        person.sendOverlayMessage(refusal.message(towed));
        return InteractionResult.FAIL;
    }

    /** Tells the players seated in {@code pod}. */
    private static void tell(PodEntity pod, String message) {
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer crew) {
                // action-bar: message.deepcharter.towing.towing_now message.deepcharter.towing.being_towed
                crew.sendOverlayMessage(Component.translatable("message.deepcharter.towing." + message));
            }
        }
    }

    /** The towed pod's owner can always take the cable off, and so can whoever may use the tower. */
    private static boolean mayFree(PodEntity towed, Optional<Charter> charter) {
        return PodComponents.mayAccess(towed, charter)
                || tower(towed)
                        .filter(tower -> PodComponents.mayAccess(tower, charter))
                        .isPresent();
    }

    private static void requireServer(PodEntity pod) {
        if (pod.level().isClientSide()) {
            throw new IllegalStateException("a tow cable is fitted on the server only");
        }
    }
}
