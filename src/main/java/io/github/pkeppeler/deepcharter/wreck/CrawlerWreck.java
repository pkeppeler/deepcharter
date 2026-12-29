package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Roz's Crawler in the bay east of Checkpoint's gate (#713, ADR 0315), a {@link LastingWreck}. She drove it through the
 * gate and went on alone, on foot, so it stands on the road with its drill toward the bay's far end. A world whose hall
 * could not be settled has none ({@link CheckpointSites}).
 */
public final class CrawlerWreck {
    /** Blocks from the hall's middle to the wreck's: halfway from the gate to the bay's end, clear of both. */
    private static final int IN_THE_BAY = 15;

    /** Blocks from the wreck within which whoever sees it has found it. */
    private static final double FOUND = 24;

    private static final LastingWreck BAY = new Bay();

    private CrawlerWreck() {}

    static void init() {
        BAY.init();
        PodEvents.HOOKED_UP.register((tower, towed) -> {
            if (towed.chassis().equals(Chassis.CRAWLER)
                    && PodComponents.registration(towed).isEmpty()
                    && towed.level() instanceof ServerLevel level) {
                PodComponents.registration(tower)
                        .ifPresent(by -> CrawlerData.readable(level.getServer()).ifPresent(data -> {
                            data.see(by.owner(), towed.getUUID());
                            data.bring(by.owner(), towed.getUUID());
                            SiphonChalk.forget(level.getServer(), by.owner());
                        }));
            }
        });
    }

    /** Whether {@code charter} has had its Crawler: it may restore no second one that it finds. */
    public static boolean hasHadItsCrawler(MinecraftServer server, CharterId charter) {
        return BAY.hasHad(server, charter);
    }

    /** False while nobody can tell which charters have had theirs: the file is of another version of the mod. */
    public static boolean isReadable(MinecraftServer server) {
        return CrawlerData.readable(server).isPresent();
    }

    /** {@link LastingWreck#awaited} for a Crawler. */
    static Optional<BlockPos> awaited(ServerLevel level, Optional<CharterId> charter, BlockPos from, int range) {
        return BAY.awaited(level, charter, from, range);
    }

    /**
     * Whether {@code player} may still find one there: they are due it, no crew is towing it home now, and none that
     * their own crew brought stands at the hangar.
     */
    static boolean isDue(ServerLevel level, ServerPlayer player) {
        return CrawlerData.readable(level.getServer())
                .filter(data -> BAY.isWaiting(level, player, data) && !BAY.isAway(level, data))
                .isPresent();
    }

    /** Whether somebody of the crew of {@code player} has seen the wreck that lies there for them now. */
    static boolean hasFound(ServerLevel level, ServerPlayer player) {
        return CrawlerData.readable(level.getServer())
                .flatMap(data -> Charters.readableCharterOf(level.getServer(), player.getUUID())
                        .flatMap(charter -> data.seen(charter.id()))
                        .filter(seen -> data.set(level.dimension())
                                .filter(find -> find.wreck().equals(seen))
                                .isPresent()))
                .filter(seen -> LastingWreck.lies(level, seen).isPresent())
                .isPresent();
    }

    /** The place of the wreck in {@code level}, if Checkpoint lies there. */
    // test-seam: a test stands a crew near it
    public static Optional<BlockPos> place(ServerLevel level) {
        return CheckpointSites.middle(level).map(middle -> middle.east(IN_THE_BAY));
    }

    private static final class Bay extends LastingWreck {
        Bay() {
            super(
                    Chassis.CRAWLER,
                    "Checkpoint",
                    "message.deepcharter.checkpoint.built_on",
                    Blocks.AIR.defaultBlockState());
        }

        @Override
        Optional<CrawlerData> data(MinecraftServer server) {
            return CrawlerData.readable(server);
        }

        /** The hall's own rows, and not its zone's: nothing else tells how far up it is. */
        @Override
        Optional<Zones.Span> zone(ServerLevel level) {
            return CheckpointSites.middle(level)
                    .map(middle -> new Zones.Span(middle.getY(), middle.getY() + Checkpoint.HEIGHT));
        }

        @Override
        Optional<BlockPos> foot(ServerLevel level, Zones.Span hall) {
            return place(level);
        }

        /** On the road, whose row is known, and on a floor laid there where somebody dug it out. */
        @Override
        Footing footing(ServerLevel level, Zones.Span hall, BlockPos foot) {
            return new Footing(new Zones.Span(foot.getY(), foot.getY()), foot.getY());
        }

        /** Never: she left it there long before anybody came. */
        @Override
        boolean mayComeInSight(ServerLevel level, FindData data) {
            return false;
        }

        /** On a cable, or at the hangar while they save for its restore: longer than a find holds the place. */
        @Override
        boolean hasOneInHand(ServerLevel level, FindData data, CharterId charter) {
            MinecraftServer server = level.getServer();
            return data.brought(charter)
                    .filter(id -> LastingWreck.lies(level, id)
                            .filter(at -> PodTowing.isOnCable(server, id)
                                    || WreckEvents.AT_HOME.invoker().isAtHome(server, id, at.dimension(), at.pos()))
                            .isPresent())
                    .isPresent();
        }

        /** Notes who has found it. */
        @Override
        void besides(ServerLevel level, BlockPos foot, List<ServerPlayer> players) {
            CrawlerData.readable(level.getServer())
                    .ifPresent(data -> data.set(level.dimension())
                            .map(FindData.Find::wreck)
                            .filter(id -> LastingWreck.lies(level, id).isPresent())
                            // entity-query: one that is not loaded is in nobody's sight
                            .map(level::getEntity)
                            .ifPresent(wreck -> players.stream()
                                    .filter(player -> !player.isSpectator() && sees(player, wreck.position(), FOUND))
                                    .flatMap(player ->
                                            Charters.readableCharterOf(level.getServer(), player.getUUID()).stream())
                                    .forEach(charter -> data.see(charter.id(), wreck.getUUID()))));
        }

        @Override
        void prepare(ServerLevel level, FindData data, PodEntity pod) {
            pod.setYRot(Direction.EAST.toYRot());
        }
    }
}
