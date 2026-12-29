package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The one place in a world where a chassis is found, which always has a wreck for a charter that has not had its own
 * (ADR 0279): the Hauler at the head of Convoy Nine ({@link ConvoyWreck}), the Badger on its shrine
 * ({@link ShrineWreck}) and the Crawler at Checkpoint ({@link CrawlerWreck}). When someone of such a charter comes near
 * and no wreck that belongs to the place lies anywhere, one is set there, an unowned wreck that any charter may tow
 * home and restore (ADR 0027). So the crew that comes second is never locked out, and neither is one whose find fell
 * into the void or was lost in a crash before it was restored. A charter has had its own once one is registered to it;
 * from then on a loss is priced by its depth (ADR 0250).
 *
 * <p>A wreck is set only while nobody is near enough to see it come, and where a player built there is no room for it:
 * whoever stands there is told.
 */
abstract class LastingWreck {
    /**
     * How far round a player's look has to turn from the place for it to be out of their view: past 100 degrees, wider
     * than the widest view the game draws.
     */
    private static final double BEHIND = -0.17;

    /** Blocks from the place within which a player is told that something built there leaves the wreck no room. */
    private static final double AT_THE_PLACE = 12;

    /**
     * Where the wreck may stand once the ground there can be read.
     *
     * @param rows   the rows its underside may be in, the lowest that fits taken
     * @param opened the row that is opened in the rock, or given a floor, when none of them fits
     */
    record Footing(Zones.Span rows, int opened) {}

    private final Chassis chassis;
    /** What the log calls the pod. */
    private final String kind;
    /** What the log calls the place. */
    private final String name;
    /** The line for whoever stands there while something they can clear leaves the wreck no room. */
    private final String builtOn;
    /** What fills the room that is opened there: the air of a cavern, or the water of a flooded road. */
    private final BlockState room;

    LastingWreck(Chassis chassis, String name, String builtOn, BlockState room) {
        this.chassis = chassis;
        this.kind = Character.toUpperCase(chassis.id().charAt(0)) + chassis.id().substring(1);
        this.name = name;
        this.builtOn = builtOn;
        this.room = room;
    }

    /** The place's record if it can be read. Never throws. */
    abstract Optional<? extends FindData> data(MinecraftServer server);

    /** The rows of the zone the place is in; empty for a level without it. */
    abstract Optional<Zones.Span> zone(ServerLevel level);

    /**
     * The corner of blocks the wreck is centred on: its column is exact, and its height the usual floor there, which
     * the ground is a few rows off. Empty while that is being worked out. Loads nothing.
     */
    abstract Optional<BlockPos> foot(ServerLevel level, Zones.Span zone);

    /** Where at {@code foot}, whose chunk is loaded, the wreck may stand. */
    abstract Footing footing(ServerLevel level, Zones.Span zone, BlockPos foot);

    /** Whether the next one may be set while somebody looks at the place. */
    abstract boolean mayComeInSight(ServerLevel level, FindData data);

    /** Whether {@code charter}, which has restored none, has one of this place's in hand and needs no other yet. */
    boolean hasOneInHand(ServerLevel level, FindData data, CharterId charter) {
        return false;
    }

    /** Makes the new wreck {@code pod} this place's own, before it enters the world. */
    void prepare(ServerLevel level, FindData data, PodEntity pod) {}

    /** The new wreck {@code pod} is in the world. */
    void placed(FindData data, PodEntity pod) {}

    /** What else the place does for {@code players}, everybody in the level, at each look. */
    void besides(ServerLevel level, BlockPos foot, List<ServerPlayer> players) {}

    final void init() {
        PodEvents.REGISTERED.register((pod, owner) -> {
            if (pod.chassis().equals(chassis) && pod.level() instanceof ServerLevel level) {
                serve(level.getServer(), owner);
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getServer().getTickCount() % WreckTuning.DEFAULT.convoyTicks() == 0) {
                tend(level);
            }
        });
    }

    /** Records that {@code charter} has had its own. Does nothing while the record cannot be read. */
    final void serve(MinecraftServer server, CharterId charter) {
        data(server).ifPresent(data -> data.serve(charter));
    }

    /** Whether {@code charter} has had its own: it may restore no second one that it finds. */
    final boolean hasHad(MinecraftServer server, CharterId charter) {
        return data(server).filter(data -> data.served(charter)).isPresent();
    }

    /**
     * Where a wreck will lie for {@code charter} once somebody of it comes near, when none lies in {@code level} now
     * and the place is within {@code range} blocks of {@code from}. For the wreck locator; loads nothing.
     */
    final Optional<BlockPos> awaited(ServerLevel level, Optional<CharterId> charter, BlockPos from, int range) {
        Optional<Zones.Span> zone = zone(level);
        if (zone.isEmpty()
                || from.getY() - range > zone.get().high()
                || from.getY() + range < zone.get().low()) {
            return Optional.empty();
        }
        return data(level.getServer())
                .filter(data -> charter.filter(id -> data.served(id) || hasOneInHand(level, data, id))
                        .isEmpty())
                .filter(data -> find(level, data).isEmpty())
                .flatMap(data -> foot(level, zone.get()))
                .filter(at -> at.distSqr(from) <= (double) range * range);
    }

    /** Sets a wreck at the place when somebody near is due one. A tick callback, so it never throws. */
    private void tend(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        try {
            Optional<Zones.Span> zone = zone(level);
            Optional<BlockPos> foot = zone.flatMap(rows -> foot(level, rows));
            if (foot.isPresent()) {
                tend(level, zone.get(), foot.get(), players);
                besides(level, foot.get(), players);
            }
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "{} in {} could not be tended", name, level.dimension().identifier(), e);
        }
    }

    private void tend(ServerLevel level, Zones.Span zone, BlockPos foot, List<ServerPlayer> players) {
        WreckTuning tuning = WreckTuning.DEFAULT;
        double near = tuning.convoyNear();
        Optional<? extends FindData> read = data(level.getServer());
        read.ifPresent(data -> follow(level, data, foot));
        // The rows first: most players are nowhere near them.
        if (read.isEmpty()
                || !Serials.get(level.getServer()).isReadable()
                || players.stream()
                        .noneMatch(player -> player.getY() > zone.low() - near && player.getY() < zone.high() + near)) {
            return;
        }
        FindData data = read.get();
        Vec3 middle = Vec3.atLowerCornerOf(foot);
        if (data.isCramped(level.dimension())
                && LoadedBlocks.isLoaded(level, foot)
                && level.getServer().getPlayerList().getPlayers().stream()
                        .anyMatch(player -> isWaiting(level, player, data))
                && find(level, data).isEmpty()) {
            sayWhatIsInTheWay(level, zone, foot, data, players);
        }
        if (players.stream()
                        .noneMatch(
                                player -> player.position().closerThan(middle, near) && isWaiting(level, player, data))
                || (!mayComeInSight(level, data)
                        && players.stream().anyMatch(player -> sees(player, middle, tuning.convoyUnseen())))) {
            return;
        }
        if (!LoadedBlocks.isLoaded(level, foot)
                || !level.areEntitiesLoaded(ChunkPos.containing(foot).pack())
                || find(level, data).isPresent()) {
            return;
        }
        standing(level, zone, foot, data).ifPresent(at -> set(level, data, at));
    }

    /**
     * Whether {@code player} could see a wreck come at {@code place}: it is within {@code range}, past which the water
     * or the fog there hides it, in front of them, and no rock stands between; or they stand where it would.
     */
    final boolean sees(ServerPlayer player, Vec3 place, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 middle = place.add(0, chassis.height() / 2.0, 0);
        Vec3 way = middle.subtract(eye);
        if (way.length() > range) {
            return false;
        }
        if (way.length() < chassis.boreWidth() + 1) {
            return true;
        }
        return player.getLookAngle().dot(way.normalize()) > BEHIND
                && player.level()
                                .clip(new ClipContext(
                                        eye, middle, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                                .getType()
                        == HitResult.Type.MISS;
    }

    /** Somebody of a charter that has not had its own, or of none: they may found one yet. */
    static boolean isDue(ServerPlayer player, FindData data) {
        Optional<Charter> charter = Charters.readableCharterOf(player.level().getServer(), player.getUUID());
        return !player.isSpectator()
                && charter.filter(found -> data.served(found.id())).isEmpty();
    }

    /** {@link #isDue}, and with none in hand to restore. */
    final boolean isWaiting(ServerLevel level, ServerPlayer player, FindData data) {
        return isDue(player, data)
                && Charters.readableCharterOf(level.getServer(), player.getUUID())
                        .filter(found -> hasOneInHand(level, data, found.id()))
                        .isEmpty();
    }

    /**
     * The place's wreck, while it holds the place: it lies somewhere for a charter to restore, and has not been away
     * for longer than {@link WreckTuning#convoyHeld}. One that a crew tows off and leaves would keep every other crew
     * waiting.
     */
    private Optional<UUID> find(ServerLevel level, FindData data) {
        long now = level.getGameTime();
        return data.set(level.dimension())
                .filter(find -> find.taken()
                        .filter(since -> now - since >= WreckTuning.DEFAULT.convoyHeld())
                        .isEmpty())
                .map(FindData.Find::wreck)
                .filter(id -> lies(level, id).isPresent());
    }

    /** Whether the place's wreck holds the place from somewhere else: a crew has it, or left it on the way. */
    final boolean isAway(ServerLevel level, FindData data) {
        return find(level, data).isPresent()
                && data.set(level.dimension()).flatMap(FindData.Find::taken).isPresent();
    }

    /**
     * Where the wreck {@code id} lies for a charter to restore: empty for one that a charter has restored, or that was
     * lost to the void, and for one whose ground is loaded and does not hold it.
     */
    static Optional<GlobalPos> lies(ServerLevel level, UUID id) {
        // entity-query: one that is not loaded is read from its sighting below
        if (level.getEntity(id) instanceof PodEntity pod) {
            return Wrecks.isWreck(pod) && PodComponents.registration(pod).isEmpty()
                    ? Optional.of(GlobalPos.of(level.dimension(), pod.blockPosition()))
                    : Optional.empty();
        }
        return WreckSightings.find(level.getServer(), id)
                .filter(seen -> seen.owner().isEmpty())
                .filter(seen -> !seen.level().equals(level.dimension())
                        || !LoadedBlocks.isLoaded(level, seen.pos())
                        || !level.areEntitiesLoaded(
                                ChunkPos.containing(seen.pos()).pack())
                        // A pod made as its chunk loads is hidden from a query until the chunk ticks (#1151).
                        || !level.isPositionEntityTicking(seen.pos()))
                .map(seen -> GlobalPos.of(seen.level(), seen.pos()));
    }

    /** Puts {@code pod}, an unowned wreck that lies at the place, on its record, unless another holds the place. */
    final void adopt(ServerLevel level, PodEntity pod) {
        data(level.getServer())
                .filter(data -> find(level, data).isEmpty())
                .ifPresent(data -> data.set(level.dimension(), new FindData.Find(pod.getUUID(), Optional.empty())));
    }

    /** Notes when the find is first seen away from the place, and that it is back. */
    private void follow(ServerLevel level, FindData data, BlockPos foot) {
        data.set(level.dimension())
                .ifPresent(find -> lies(level, find.wreck()).ifPresent(at -> {
                    double near = WreckTuning.DEFAULT.convoyNear();
                    boolean away = !at.dimension().equals(level.dimension())
                            || at.pos().distSqr(foot) > near * near;
                    if (away != find.taken().isPresent()) {
                        data.set(
                                level.dimension(),
                                new FindData.Find(
                                        find.wreck(), away ? Optional.of(level.getGameTime()) : Optional.empty()));
                    }
                }));
    }

    /**
     * The lowest place at {@code foot} where the wreck fits on solid ground. There can be none, in a world from before
     * the place or where somebody dug, and then the rock is opened for it, or a floor laid under it.
     */
    private Optional<Vec3> standing(ServerLevel level, Zones.Span zone, BlockPos foot, FindData data) {
        Footing footing = footing(level, zone, foot);
        Optional<Vec3> found = fits(level, footing, foot);
        if (found.isEmpty()) {
            int half = chassis.boreWidth() / 2;
            BlockPos corner = foot.atY(footing.opened());
            BlockPos from = corner.offset(-half, 0, -half);
            BlockPos to = corner.offset(half - 1, chassis.boreHeight(), half - 1);
            if (isClear(level, AABB.encapsulatingFullBlocks(from, to))) {
                WreckRoom.open(level, from, to, room);
                found = fits(level, footing, foot);
            }
        }
        if (found.isPresent()) {
            data.roomFound(level.dimension());
        } else if (data.firstCramped(level.dimension())) {
            DeepCharter.LOGGER.warn(
                    "There is no room for a {} at {} at {} in {}",
                    kind,
                    name,
                    foot.toShortString(),
                    level.dimension().identifier());
        }
        // Somebody in the way is not for the log: it waits for them.
        return found.filter(at -> isClear(level, box(at)));
    }

    /**
     * Tells whoever stands at a place that somebody built on why no wreck lies there, and what brings one, for as long
     * as one is due.
     */
    private void sayWhatIsInTheWay(
            ServerLevel level, Zones.Span zone, BlockPos foot, FindData data, List<ServerPlayer> players) {
        Vec3 middle = Vec3.atLowerCornerOf(foot);
        List<ServerPlayer> there = players.stream()
                .filter(player -> player.position().closerThan(middle, AT_THE_PLACE))
                .toList();
        if (there.isEmpty()) {
            return;
        }
        if (fits(level, footing(level, zone, foot), foot).isPresent()) {
            data.roomFound(level.dimension());
            return;
        }
        // action-bar: message.deepcharter.convoy.built_on message.deepcharter.shrine.built_on
        // action-bar: message.deepcharter.checkpoint.built_on
        there.forEach(player -> player.sendOverlayMessage(Component.translatable(builtOn)));
    }

    private Optional<Vec3> fits(ServerLevel level, Footing footing, BlockPos foot) {
        for (int y = footing.rows().low(); y <= footing.rows().high(); y++) {
            Vec3 at = Vec3.atLowerCornerOf(foot.atY(y));
            if (level.noBlockCollision(null, box(at))
                    && !level.noBlockCollision(null, box(at).move(0, -1, 0).setMaxY(y))) {
                return Optional.of(at);
            }
        }
        return Optional.empty();
    }

    private AABB box(Vec3 at) {
        double half = chassis.width() / 2.0;
        return new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + chassis.height(), at.z + half);
    }

    private static boolean isClear(ServerLevel level, AABB box) {
        // entity-query: who is in the way now, in the one chunk that tend has checked; it waits for them to move
        return level.getEntities(null, box).isEmpty();
    }

    private void set(ServerLevel level, FindData data, Vec3 at) {
        Pods.spawn(level, PodRegistry.typeOf(chassis), EntitySpawnReason.STRUCTURE, PodReason.FOUND, pod -> {
                    pod.setPos(at);
                    pod.setHull(0f);
                    prepare(level, data, pod);
                })
                .ifPresentOrElse(
                        pod -> {
                            data.set(level.dimension(), new FindData.Find(pod.getUUID(), Optional.empty()));
                            placed(data, pod);
                            DeepCharter.LOGGER.info(
                                    "Set the {}'s wreck {} at {} at {} in {}",
                                    kind,
                                    pod.getUUID(),
                                    name,
                                    pod.blockPosition().toShortString(),
                                    level.dimension().identifier());
                        },
                        () -> DeepCharter.LOGGER.error("The world refused the {} at {}", kind, name));
    }
}
