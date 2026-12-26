package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.LymphiumNodeFeature;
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
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Hauler at the head of Convoy Nine (#2550, ADR 0279). There is always one for a charter that has not had its own:
 * when someone of such a charter comes near the head and no unowned Hauler set here lies anywhere in the level, one is
 * set at the head, an unowned wreck that any charter may tow home and restore (ADR 0027). So the crew that comes second
 * is never locked out, and neither is one whose find fell into the void or was lost in a crash before it was restored.
 * A charter has had its Hauler once one is registered to it; from then on a loss is priced by its depth (ADR 0250).
 *
 * <p>The first is HAULER-0009 ({@link Serials#FAMOUS_HAULER}), and so is each one set until that number is registered.
 * A later one is set only while nobody is near enough to see it come.
 */
public final class ConvoyWreck {
    /**
     * How far round a player's look has to turn from the head for it to be out of their view: past 100 degrees, wider
     * than the widest view the game draws.
     */
    private static final double BEHIND = -0.17;

    private ConvoyWreck() {}

    static void init() {
        PodEvents.REGISTERED.register((pod, owner) -> {
            if (pod.chassis().equals(Chassis.HAULER) && pod.level() instanceof ServerLevel level) {
                ConvoyData.readable(level.getServer()).ifPresent(data -> data.serve(owner));
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getServer().getTickCount() % WreckTuning.DEFAULT.convoyTicks() == 0) {
                tend(level);
            }
        });
    }

    /** Whether the charter of {@code player} has had its Hauler. False for a player on none, and while unreadable. */
    public static boolean hasHadItsHauler(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        return ConvoyData.readable(server)
                .flatMap(data ->
                        Charters.readableCharterOf(server, player.getUUID()).map(charter -> data.served(charter.id())))
                .orElse(false);
    }

    /**
     * Where a Hauler will lie for {@code charter} once somebody of it comes near, when none lies in {@code level} now
     * and the head is within {@code range} blocks of {@code from}: the head's column is exact, and its height the
     * road's usual floor, which the ground there is a few rows off. For the wreck locator; loads nothing.
     */
    static Optional<BlockPos> awaited(ServerLevel level, Optional<CharterId> charter, BlockPos from, int range) {
        Optional<Zones.Span> road = road(level);
        if (road.isEmpty()
                || from.getY() - range > road.get().high()
                || from.getY() + range < road.get().low()) {
            return Optional.empty();
        }
        return ConvoyData.readable(level.getServer())
                .filter(data -> charter.filter(data::served).isEmpty())
                .filter(data -> find(level, data).isEmpty())
                .map(data -> ConvoyNine.head(level, road.get().low() + WreckTuning.DEFAULT.convoyFloor()))
                .filter(at -> at.distSqr(from) <= (double) range * range);
    }

    /** Sets a Hauler at the head when somebody near is due one. A tick callback, so it never throws. */
    private static void tend(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        try {
            Optional<Zones.Span> road = road(level);
            if (road.isPresent()) {
                tend(level, road.get(), players);
                mendNode(level, players);
            }
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "Convoy Nine's head in {} could not be tended",
                    level.dimension().identifier(),
                    e);
        }
    }

    private static void tend(ServerLevel level, Zones.Span road, List<ServerPlayer> players) {
        WreckTuning tuning = WreckTuning.DEFAULT;
        double near = tuning.convoyNear();
        // The rows first: they need no trace of the line, and most players are nowhere near them.
        if (players.stream()
                .noneMatch(player -> player.getY() > road.low() - near && player.getY() < road.high() + near)) {
            return;
        }
        Vec3 head = Vec3.atLowerCornerOf(ConvoyNine.head(level, road.low() + tuning.convoyFloor()));
        if (players.stream().anyMatch(player -> player.position().closerThan(head, tuning.convoyHymnNear()))) {
            ConvoyHymn.sing(level, BlockPos.containing(head));
        }
        Optional<ConvoyData> data = ConvoyData.readable(level.getServer());
        if (data.isEmpty() || !Serials.get(level.getServer()).isReadable()) {
            return;
        }
        boolean before = data.get().set(level.dimension()).isPresent();
        if (players.stream().noneMatch(player -> player.position().closerThan(head, near) && isDue(player, data.get()))
                || (before && players.stream().anyMatch(player -> sees(player, head, tuning.convoyUnseen())))) {
            return;
        }
        ChunkPos chunk = ChunkPos.containing(BlockPos.containing(head));
        if (!LoadedBlocks.isLoaded(level, BlockPos.containing(head))
                || !level.areEntitiesLoaded(chunk.pack())
                || find(level, data.get()).isPresent()) {
            return;
        }
        standing(level, road, head).ifPresent(at -> set(level, data.get(), at));
    }

    /**
     * Whether {@code player} could see a Hauler come at {@code head}: it is within {@code range}, past which the road's
     * water hides it, in front of them, and no rock stands between; or they stand where it would.
     */
    private static boolean sees(ServerPlayer player, Vec3 head, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 middle = head.add(0, Chassis.HAULER.height() / 2.0, 0);
        Vec3 way = middle.subtract(eye);
        if (way.length() > range) {
            return false;
        }
        if (way.length() < Chassis.HAULER.boreWidth() + 1) {
            return true;
        }
        return player.getLookAngle().dot(way.normalize()) > BEHIND
                && player.level()
                                .clip(new ClipContext(
                                        eye, middle, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player))
                                .getType()
                        == HitResult.Type.MISS;
    }

    /**
     * Sets the Lymphium node where it should be when somebody is near its place and it is not there: a world whose
     * Basin was generated before there was one would lock every crew out of its Hauler.
     */
    private static void mendNode(ServerLevel level, List<ServerPlayer> players) {
        Zones.Span basin = Zones.span(ConvoyNine.band(level).orElseThrow(), ConvoyNine.BASIN_ZONE);
        if (players.stream().noneMatch(player -> player.getY() >= basin.low() && player.getY() <= basin.high())) {
            return;
        }
        BlockPos place = ConvoyNine.head(level, basin.low());
        double near = WreckTuning.DEFAULT.convoyUnseen();
        if (!LoadedBlocks.isLoaded(level, place)
                || players.stream()
                        .noneMatch(player -> player.position()
                                .closerThan(Vec3.atBottomCenterOf(place.atY(player.getBlockY())), near))) {
            return;
        }
        Optional<BlockPos> floor = Optional.empty();
        for (int y = basin.high(); y > basin.low() + LymphiumNodeFeature.OVER_FLOOR; y--) {
            BlockPos at = place.atY(y);
            if (level.getBlockState(at).is(LayerBlocks.LYMPHIUM_NODE)) {
                return;
            }
            if (level.getBlockState(at).is(Blocks.WATER)
                    && level.getBlockState(at.below()).is(LayerBlocks.GROUND)) {
                floor = Optional.of(at);
            }
        }
        floor.ifPresent(at -> {
            level.setBlock(at, LymphiumNodeBlock.underWater(), Block.UPDATE_ALL);
            DeepCharter.LOGGER.info(
                    "Set the Lymphium node at {} in {}, whose Basin had none",
                    at.toShortString(),
                    level.dimension().identifier());
        });
    }

    /** Somebody of a charter that has had no Hauler, or of none: they may found one yet. */
    private static boolean isDue(ServerPlayer player, ConvoyData data) {
        Optional<Charter> charter = Charters.readableCharterOf(player.level().getServer(), player.getUUID());
        return !player.isSpectator()
                && charter.filter(found -> data.served(found.id())).isEmpty();
    }

    /**
     * The last wreck set at the head of {@code level}, if it still lies somewhere for a charter to restore: not one a
     * charter has restored, scrapped or lost to the void, nor one whose ground is loaded and does not hold it.
     */
    static Optional<UUID> find(ServerLevel level, ConvoyData data) {
        return data.set(level.dimension()).filter(id -> {
            // entity-query: one that is not loaded is read from its sighting below
            if (level.getEntity(id) instanceof PodEntity pod) {
                return Wrecks.isWreck(pod) && PodComponents.registration(pod).isEmpty();
            }
            return WreckSightings.find(level.getServer(), id)
                    .filter(seen -> seen.owner().isEmpty())
                    .filter(seen -> !seen.level().equals(level.dimension())
                            || !LoadedBlocks.isLoaded(level, seen.pos())
                            || !level.areEntitiesLoaded(
                                    ChunkPos.containing(seen.pos()).pack()))
                    .isPresent();
        });
    }

    /** The lowest place in the road's rows at the head's column where a Hauler fits on solid ground. */
    private static Optional<Vec3> standing(ServerLevel level, Zones.Span road, Vec3 head) {
        double half = Chassis.HAULER.width() / 2.0;
        for (int y = road.low() + 1; y + Chassis.HAULER.boreHeight() <= road.high(); y++) {
            AABB box = new AABB(
                    head.x - half, y, head.z - half, head.x + half, y + Chassis.HAULER.height(), head.z + half);
            if (level.noBlockCollision(null, box)
                    && !level.noBlockCollision(null, box.move(0, -1, 0).setMaxY(y))) {
                return Optional.of(new Vec3(head.x, y, head.z));
            }
        }
        DeepCharter.LOGGER.warn(
                "There is no room for a Hauler at the head of Convoy Nine at {} in {}",
                BlockPos.containing(head).toShortString(),
                level.dimension().identifier());
        return Optional.empty();
    }

    private static void set(ServerLevel level, ConvoyData data, Vec3 at) {
        boolean named = !Serials.get(level.getServer()).isHeld(Serials.FAMOUS_HAULER);
        Pods.spawn(level, PodRegistry.HAULER, EntitySpawnReason.STRUCTURE, PodReason.FOUND, pod -> {
                    pod.setPos(at);
                    pod.setYRot(ConvoyNine.line(level).head().facing().toYRot());
                    pod.setHull(0f);
                    if (named) {
                        PodComponents.markLore(pod, Serials.FAMOUS_HAULER);
                        pod.setCustomName(Component.literal(Serials.FAMOUS_HAULER));
                    }
                })
                .ifPresentOrElse(
                        pod -> {
                            data.set(level.dimension(), pod.getUUID());
                            DeepCharter.LOGGER.info(
                                    "Set the Hauler's wreck {} at the head of Convoy Nine at {} in {}",
                                    pod.getUUID(),
                                    pod.blockPosition().toShortString(),
                                    level.dimension().identifier());
                        },
                        () -> DeepCharter.LOGGER.error("The world refused the Hauler at the head of Convoy Nine"));
    }

    private static Optional<Zones.Span> road(ServerLevel level) {
        return ConvoyNine.band(level).map(ConvoyWreck::road);
    }

    private static Zones.Span road(Band band) {
        return Zones.span(band, ConvoyNine.ROAD_ZONE);
    }
}
