package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.CheckpointSites;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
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

    private static final LastingWreck BAY = new Bay();

    private CrawlerWreck() {}

    static void init() {
        BAY.init();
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

    /** Whether {@code player} may still find one there: they are due it, and no crew is towing it home now. */
    static boolean isDue(ServerLevel level, ServerPlayer player) {
        return CrawlerData.readable(level.getServer())
                .filter(data -> LastingWreck.isDue(player, data) && !BAY.isAway(level, data))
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

        @Override
        void prepare(ServerLevel level, FindData data, PodEntity pod) {
            pod.setYRot(Direction.EAST.toYRot());
        }
    }
}
