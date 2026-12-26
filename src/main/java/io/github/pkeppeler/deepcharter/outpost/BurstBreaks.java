package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.SporeClouds;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Terrain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * What a Drifter's burst breaks (ADR 0072, 0179): the gas eats the blocks it reaches ({@link OutpostShell#reachFrom})
 * that are in the closed set {@link #EATS} and that the depth does not hold ({@link OutpostSettling#breakable}),
 * nearest first, at most {@link ShellTuning#burstBreaks}. The set holds only what a player builds with (felt, stalk
 * planks and the solid pieces made of them, salvage timber with its beams and posts, wool, glass, the furnaces, a
 * chest, a crafting table), so a burst never eats the world's rock, a landmark or a quest prop, whose blocks are not in
 * it. The mine's timbering is that same timber (#2443), and the depth keeps it: every timbered structure stands in
 * layers 1 and 2, which ask no rating of a block. A block with no collision
 * (a sign, a button, a pressure plate) is open air to the gas, so none is in the set. It applies wherever a drifter
 * bursts, at an outpost's machine or beside a lined bore. A storage block spills into a heap. What was fixed to an
 * eaten block goes with it and drops nothing, as in a visit ({@link VisitBreaks}). Each break shows the
 * block's own crumble, and the players near are told once a while what ate it and what holds.
 */
public final class BurstBreaks {
    /** The blocks a burst may eat, if the depth does not hold them: a closed set of what players build with. */
    public static final TagKey<Block> EATS =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "burst_breaks"));
    /** How near a burst that ate something a player must be to be told. */
    private static final double TOLD_WITHIN = 16;
    /** The least game ticks between two of these lines to one player: one burst after another tells once. */
    private static final long TOLD_EVERY_TICKS = 600;

    /** When each player online was last told, in game time. Server thread only. */
    private static final Map<UUID, Long> TOLD = new HashMap<>();

    private BurstBreaks() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(_ -> TOLD.clear());
        // One who leaves and comes back is told afresh, and the map holds only the players online.
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, _) -> TOLD.remove(handler.getPlayer().getUUID()));
        SporeClouds.RELEASED.register((level, centre, radius) -> {
            if (!apply(level, centre, radius, ShellTuning.DEFAULT.burstBreaks()).isEmpty()) {
                tell(level, centre);
            }
        });
    }

    /** True when a burst at {@code y} of {@code level} may eat {@code state}. */
    private static boolean eats(ServerLevel level, int y, BlockState state) {
        return state.is(EATS)
                && OutpostSettling.breakable(DepthRatings.requiredAt(level, y)).test(state);
    }

    /** Tells each player near {@code centre} what the gas ate, at most once every {@link #TOLD_EVERY_TICKS}. */
    private static void tell(ServerLevel level, Vec3 centre) {
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || player.distanceToSqr(centre) > TOLD_WITHIN * TOLD_WITHIN) {
                continue;
            }
            Long last = TOLD.get(player.getUUID());
            if (last != null && now - last < TOLD_EVERY_TICKS && now >= last) {
                continue;
            }
            TOLD.put(player.getUUID(), now);
            player.sendOverlayMessage(Component.translatable("notice.deepcharter.outpost.burst_ate"));
        }
    }

    /**
     * Breaks up to {@code most} of the blocks a burst at {@code centre} reaches within {@code radius} that it may eat
     * ({@link #eats}). Returns where it broke, nearest first.
     */
    public static List<BlockPos> apply(ServerLevel level, Vec3 centre, double radius, int most) {
        List<BlockPos> broken = new ArrayList<>();
        List<BlockPos> changed = new ArrayList<>();
        if (most <= 0) {
            return broken;
        }
        for (BlockPos pos : OutpostShell.reachFrom(Terrain.of(level), centre, radius)) {
            BlockState state = level.getBlockState(pos);
            if (!eats(level, pos.getY(), state)) {
                continue;
            }
            // What was fixed to the block goes with it and crumbles as it does.
            VisitBreaks.breakOne(level, pos, new HashMap<>()).gone().forEach((cell, was) -> {
                level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, cell, Block.getId(was));
                changed.add(cell);
            });
            broken.add(pos);
            if (broken.size() == most) {
                break;
            }
        }
        if (!broken.isEmpty()) {
            BoundingBox box =
                    BoundingBox.encapsulatingPositions(changed).orElseThrow().inflatedBy(1);
            LightSync.holdSendUntilLit(
                    level,
                    new BlockPos(box.minX(), box.minY(), box.minZ()),
                    new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
        }
        return broken;
    }
}
