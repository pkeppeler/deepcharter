package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.gen.StillRiversFeature;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The way to Roz's Crawler (#713, ADR 0315): she chalked it on the Company's siphon pipes in the Arteries on her way.
 * Whoever sees a pipe from near reads the rough way from it on the action bar, and from then on their objective line
 * keeps it ({@link #way}), for as long as their charter is due a Crawler and no crew has the wreck. The next pipe that
 * speaks stands some way on, and the last one speaks again to whoever comes back to it. What each has read is not
 * saved: after a restart the next pipe says it.
 */
public final class SiphonChalk {
    /** The distance is told in steps of this many blocks, as the way to another Prospector is. */
    private static final int STEP = 50;

    private static final ResourceKey<Feature> RIVERS =
            ResourceKey.create(Registries.FEATURE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "still_rivers"));

    /** The last pipe a player has read, and the server's ticks when they were last beside it and when they read it. */
    private record Read(BlockPos pipe, int beside, int at) {}

    private static final Map<UUID, Read> READ = new HashMap<>();

    private SiphonChalk() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            if (level.getServer().getTickCount() % ChalkTuning.DEFAULT.lookTicks() == 0) {
                look(level);
            }
        });
        ServerPlayerEvents.LEAVE.register(player -> READ.remove(player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> READ.clear());
    }

    /** A tick callback, so it never throws. */
    private static void look(ServerLevel level) {
        try {
            Optional<BlockPos> wreck = CrawlerWreck.place(level);
            if (wreck.isEmpty()) {
                return;
            }
            List<StillRiversFeature.River> rivers = rivers(level);
            for (ServerPlayer player : level.players()) {
                pipeNear(level, player, rivers)
                        .filter(pipe -> isNews(level, player, pipe) && !PlayerHolds.any(player))
                        .filter(pipe -> CrawlerWreck.isDue(level, player) && sees(level, player, pipe))
                        .ifPresent(pipe -> read(player, pipe, wreck.get()));
            }
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "The chalk in {} could not be read", level.dimension().identifier(), e);
        }
    }

    /** The rivers as the world's data has them; none where a data pack has taken them out. */
    // test-seam: a test stands a pipe where the first of them would have one
    public static List<StillRiversFeature.River> rivers(ServerLevel level) {
        return level.registryAccess()
                .lookupOrThrow(Registries.FEATURE)
                .getOptional(RIVERS)
                .filter(StillRiversFeature.class::isInstance)
                .map(StillRiversFeature.class::cast)
                .map(StillRiversFeature::rivers)
                .orElse(List.of());
    }

    /**
     * The foot of the siphon pipe nearest {@code player}, if one is near. It stands on a river's surface, whose row is
     * known, so one row of blocks is read for a river.
     */
    private static Optional<BlockPos> pipeNear(
            ServerLevel level, ServerPlayer player, List<StillRiversFeature.River> rivers) {
        int near = ChalkTuning.DEFAULT.near();
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos at = player.blockPosition();
        BlockPos.MutableBlockPos foot = new BlockPos.MutableBlockPos();
        Optional<BlockPos> nearest = Optional.empty();
        double best = near * near;
        for (StillRiversFeature.River river : rivers) {
            int up = at.getY() - Mth.clamp(at.getY(), river.surface() + 1, river.arteryTop());
            if (Math.abs(up) > near) {
                continue;
            }
            for (int dx = -near; dx <= near; dx++) {
                for (int dz = -near; dz <= near; dz++) {
                    double away = dx * dx + dz * dz + up * up;
                    if (away <= best && isPipe(blocks, foot.set(at.getX() + dx, river.surface() + 1, at.getZ() + dz))) {
                        best = away;
                        nearest = Optional.of(foot.immutable());
                    }
                }
            }
        }
        return nearest;
    }

    /** Whether the world's pipe stands at {@code foot}: an upright length of brass with pipe on it. */
    private static boolean isPipe(LoadedBlocks blocks, BlockPos foot) {
        return isUpright(blocks.getBlockState(foot), ColonyKit.PIPE_BRASS.defaultBlockState())
                && isUpright(blocks.getBlockState(foot.above()), ColonyKit.PIPE.defaultBlockState());
    }

    private static boolean isUpright(BlockState state, BlockState pipe) {
        return state.is(pipe.getBlock()) && state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y;
    }

    /** Whether {@code pipe} has something to say to {@code player}. Notes that they are beside the last they read. */
    private static boolean isNews(ServerLevel level, ServerPlayer player, BlockPos pipe) {
        Read read = READ.get(player.getUUID());
        if (read == null) {
            return true;
        }
        if (!read.pipe().equals(pipe)) {
            return across(read.pipe(), pipe) >= ChalkTuning.DEFAULT.apart();
        }
        int now = level.getServer().getTickCount();
        if (now - read.beside() >= ChalkTuning.DEFAULT.again()) {
            return true;
        }
        READ.put(player.getUUID(), new Read(pipe, now, read.at()));
        return false;
    }

    /** {@code charter} has the wreck on its cable: nobody of it is on the way there any more. */
    static void forget(MinecraftServer server, CharterId charter) {
        READ.keySet()
                .removeIf(reader -> Charters.readableCharterOf(server, reader)
                        .filter(found -> found.id().equals(charter))
                        .isPresent());
    }

    /**
     * The way from where {@code player} is to Roz's Crawler, for a while after they have read a pipe and for as long as
     * it is there for them and nobody of their crew has found it; roughly, as the chalk has it. Never throws and loads nothing.
     */
    public static Optional<ProspectorTrail.Way> way(ServerPlayer player) {
        ServerLevel level = player.level();
        return CrawlerWreck.place(level)
                .filter(place -> hasReadLately(player))
                .filter(place -> CrawlerWreck.isDue(level, player) && !CrawlerWreck.hasFound(level, player))
                .map(place -> ProspectorTrail.way(
                        level,
                        player.blockPosition(),
                        new ProspectorTrail.Place(level.dimension(), place, Checkpoint.HEIGHT)));
    }

    /** {@code player} has just read {@code pipe}. */
    static void note(ServerPlayer player, BlockPos pipe) {
        int now = player.level().getServer().getTickCount();
        READ.put(player.getUUID(), new Read(pipe, now, now));
    }

    /** Makes the last pipe {@code player} read {@code ticks} older. */
    static void age(ServerPlayer player, int ticks) {
        READ.computeIfPresent(player.getUUID(), (id, read) -> new Read(read.pipe(), read.beside(), read.at() - ticks));
    }

    private static boolean hasReadLately(ServerPlayer player) {
        Read read = READ.get(player.getUUID());
        return read != null && player.level().getServer().getTickCount() - read.at() < ChalkTuning.DEFAULT.keeps();
    }

    /** Whether nothing stands between {@code player}'s eyes and the pipe, at their height or its foot. */
    private static boolean sees(ServerLevel level, ServerPlayer player, BlockPos foot) {
        Vec3 eye = player.getEyePosition();
        BlockPos length = foot.atY(Math.max(foot.getY(), Mth.floor(eye.y)));
        return isSeen(level, player, eye, length) || isSeen(level, player, eye, foot.above());
    }

    private static boolean isSeen(ServerLevel level, ServerPlayer player, Vec3 eye, BlockPos length) {
        BlockHitResult hit = level.clip(new ClipContext(
                eye, Vec3.atCenterOf(length), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().getX() == length.getX()
                && hit.getBlockPos().getZ() == length.getZ();
    }

    private static void read(ServerPlayer player, BlockPos pipe, BlockPos wreck) {
        note(player, pipe);
        // action-bar: message.deepcharter.chalk.close message.deepcharter.chalk.way message.deepcharter.chalk.far
        player.sendOverlayMessage(line(pipe, wreck));
        SoundPackets.playTo(player, DeepSound.UI_CONFIRM);
    }

    /** What the chalk on {@code pipe} says of a wreck at {@code wreck}, which lies under every river. */
    // test-seam: a test reads the line at each distance
    public static Component line(BlockPos pipe, BlockPos wreck) {
        ChalkTuning tuning = ChalkTuning.DEFAULT;
        double away = across(pipe, wreck);
        if (away < tuning.close()) {
            return Component.translatable("message.deepcharter.chalk.close");
        }
        // By the figure it shows, so that the two agree.
        long metres = Math.round(away / STEP) * STEP;
        return Component.translatable(
                metres <= tuning.tow() ? "message.deepcharter.chalk.way" : "message.deepcharter.chalk.far",
                metres,
                Component.translatable("deepcharter.compass."
                        + WreckLocator.Reading.compassPoint(wreck.getX() - pipe.getX(), wreck.getZ() - pipe.getZ())));
    }

    private static double across(BlockPos from, BlockPos to) {
        return Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
    }
}
