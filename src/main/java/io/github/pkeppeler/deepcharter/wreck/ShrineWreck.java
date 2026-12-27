package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.UnvisitedWrecks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * The Badger on its shrine in the Quiet (#2551, ADR 0279), a {@link LastingWreck}. The first is set as the shrine's
 * chunk first loads ({@link BadgerWreck}); each one after it here, on the same floor. It is grown in as the first was,
 * so the Hush wakes over it for a charter that has not beaten it ({@code Hush}). Nothing else of the shrine comes
 * back: the offering was the first crew's to take.
 *
 * <p>Worlds from before this have no record of who has had a Badger. A charter counts once a Badger of its own loads,
 * and from the start if one is on the list of its lost pods or a later start gave it one.
 */
public final class ShrineWreck {
    /** Rows under and over the worked-out floor that are tried where nothing of the shrine is left to tell it by. */
    private static final int SLACK_DOWN = 4;

    private static final int SLACK_UP = 8;

    private static final LastingWreck SHRINE = new Shrine();

    private ShrineWreck() {}

    static void init() {
        SHRINE.init();
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof PodEntity pod && pod.chassis().equals(Chassis.BADGER)) {
                onLoad(level, pod);
            }
        });
    }

    /** Notes whose {@code pod} is, or that it is the wreck the world set on the shrine, now or before this build. */
    private static void onLoad(ServerLevel level, PodEntity pod) {
        Optional<PodComponents.Registration> owned = PodComponents.registration(pod);
        if (owned.isPresent()) {
            serve(level.getServer(), owned.get().owner());
        } else if (Wrecks.isWreck(pod)
                && BadgerShrine.isSite(level.getSeed(), pod.chunkPosition())
                && BadgerWreck.quiet(level)
                        .filter(rows -> pod.getBlockY() >= rows.low() && pod.getBlockY() <= rows.high())
                        .isPresent()) {
            SHRINE.adopt(level, pod);
        }
    }

    /** Whether {@code charter} has had its Badger: it may restore no second one that it finds. */
    public static boolean hasHadItsBadger(MinecraftServer server, CharterId charter) {
        return SHRINE.hasHad(server, charter);
    }

    /**
     * Whether the shrine's one Fermium is likely there still: no charter on record has had a Badger, so none has had a
     * reason to dig it out. False while the record cannot be read.
     */
    public static boolean isOfferingLeft(MinecraftServer server) {
        return ShrineData.readable(server).filter(data -> !data.servedAny()).isPresent();
    }

    /** Records that {@code charter} has had its Badger by another way than a registration this build saw. */
    public static void serve(MinecraftServer server, CharterId charter) {
        SHRINE.serve(server, charter);
    }

    /** {@link LastingWreck#awaited} for a Badger. */
    static Optional<BlockPos> awaited(ServerLevel level, Optional<CharterId> charter, BlockPos from, int range) {
        return SHRINE.awaited(level, charter, from, range);
    }

    /**
     * Takes the wreck off its shrine while nobody in the world is due one, in a world started late whose crew has its
     * Badger already (#2345). Does nothing while the shrine's chunk is not loaded, so it is asked again and again. The
     * Notes and the offering stay, and so does a wreck that somebody has on a cable.
     */
    public static void takeBack(ServerLevel level) {
        MinecraftServer server = level.getServer();
        ChunkPos at = BadgerShrine.chunk(level.getSeed());
        if (!LoadedBlocks.isLoaded(level, at.getMiddleBlockPosition(0))
                || ShrineData.readable(server)
                        .filter(data -> !isAnyoneDue(server, data))
                        .isEmpty()) {
            return;
        }
        AABB column = new AABB(
                at.getMinBlockX(),
                level.getMinY(),
                at.getMinBlockZ(),
                at.getMaxBlockX() + 1,
                level.getMaxY(),
                at.getMaxBlockZ() + 1);
        // entity-query: one that is not there yet is taken at a later look
        for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, column)) {
            if (pod.chassis().equals(Chassis.BADGER)
                    && pod.hull() <= 0
                    && !PodTowing.isTowed(pod)
                    && PodComponents.registration(pod).isEmpty()) {
                Pods.remove(pod, PodReason.TAKEN_BACK);
                DeepCharter.LOGGER.info("Took the Badger's wreck {} off its shrine: a crew has it", pod.getUUID());
            }
        }
    }

    /** Whether a charter with a crew, or somebody online who may found one, has not had a Badger. */
    private static boolean isAnyoneDue(MinecraftServer server, ShrineData data) {
        return !Charters.isReadable(server)
                || Charters.allOrThrow(server).stream()
                        .anyMatch(charter -> !charter.dormant() && !data.served(charter.id()))
                || server.getPlayerList().getPlayers().stream().anyMatch(player -> LastingWreck.isDue(player, data));
    }

    private static final class Shrine extends LastingWreck {
        Shrine() {
            super(
                    Chassis.BADGER,
                    "the Badger's shrine",
                    "message.deepcharter.shrine.built_on",
                    Blocks.AIR.defaultBlockState());
        }

        @Override
        Optional<ShrineData> data(MinecraftServer server) {
            return ShrineData.readable(server);
        }

        @Override
        Optional<Zones.Span> zone(ServerLevel level) {
            return BadgerWreck.quiet(level);
        }

        @Override
        Optional<BlockPos> foot(ServerLevel level, Zones.Span quiet) {
            return UnvisitedWrecks.shrine(level);
        }

        /** On the shrine's own floor while anything of it is left to tell the row by, dug away or not. */
        @Override
        Footing footing(ServerLevel level, Zones.Span quiet, BlockPos foot) {
            return BadgerWreck.laidFloor(level, quiet)
                    .map(floor -> new Footing(new Zones.Span(floor, floor), floor))
                    .orElseGet(() -> new Footing(
                            new Zones.Span(
                                    Math.max(quiet.low() + 1, foot.getY() - SLACK_DOWN),
                                    Math.min(quiet.high() - Chassis.BADGER.boreHeight(), foot.getY() + SLACK_UP)),
                            foot.getY()));
        }

        /** Never: the first lay there before anybody came. */
        @Override
        boolean mayComeInSight(ServerLevel level, FindData data) {
            return false;
        }
    }
}
