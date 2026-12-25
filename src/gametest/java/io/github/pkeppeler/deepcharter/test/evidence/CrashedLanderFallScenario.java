package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.surface.LanderBlocks;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Evidence scenario "crashed-lander-fall" (#471): everything that holds the lander up is gone but the foot of one leg;
 * the player breaks that, and the hull comes down. The GIF is a frame a tick from just before the break; the stills are
 * before it, half way, and the salvage on the ground.
 */
public class CrashedLanderFallScenario extends EvidenceScenario {
    private static final int BEFORE = 12;
    private static final int HALF_WAY = 7;
    private static final int FALLING = 45;
    private static final int SETTLED = 40;

    /** East of the foot by this many blocks and more there are only the parachute and its lines. */
    private static final int LINES = 14;

    /** The foot of the leg on the far side of the road: its middle, south of the lander's own. */
    private static final int LAST_FOOT = 8;

    @Override
    protected String name() {
        return "crashed-lander-fall";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try {
            TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
                world.settleLimit(240);
                CrashSite site = world.serverGet(
                        server -> CrashSite.of(server).orElseThrow(() -> new AssertionError("no lander fell")));
                context.runOnClient(client -> client.options.particles().set(ParticleStatus.ALL));
                BlockPos last = world.serverGet(server -> leaveOneFoot(server, site));
                var views = new CrashedLanderScenario.Views(world, site);
                views.shoot("before", 3, 9, 0, -30, 4);
                for (int i = 0; i < BEFORE; i++) {
                    context.waitTick();
                    frame(context);
                }
                world.serverDo(server ->
                        server.getPlayerList().getPlayers().getFirst().gameMode.destroyBlock(last));
                for (int i = 0; i < FALLING; i++) {
                    context.waitTick();
                    frame(context);
                    if (i == HALF_WAY) {
                        screenshot(context, "half-way");
                    }
                }
                context.waitTicks(SETTLED);
                // Not a settled still: that clears the items away.
                views.look(0, 1, -15, -12, 2.62, SETTLED);
                screenshot(context, "salvage");
                boolean down = world.serverGet(server -> server.overworld()
                        .getBlockState(site.foot().above(12).east(8))
                        .isAir());
                if (!down) {
                    throw new AssertionError("the hull still stands");
                }
            });
        } finally {
            HaulRoadPins.built = false;
        }
    }

    /** Takes away all that holds the lander up but one foot, whose middle block it returns. */
    private static BlockPos leaveOneFoot(MinecraftServer server, CrashSite site) {
        ServerLevel level = server.overworld();
        BlockPos foot = site.foot();
        int side = site.mirrored() ? -1 : 1;
        BoundingBox area = site.areas().getFirst();
        List<BlockPos> middle = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                area.minX(), foot.getY() - 4, area.minZ(), area.maxX(), foot.getY() + 20, area.maxZ())) {
            boolean stands = !LanderBlocks.is(level.getBlockState(pos.below()))
                    && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
            boolean lines = pos.getX() >= foot.getX() + LINES
                    && level.getBlockState(pos).is(LanderBlocks.STRUT);
            boolean near = pos.getX() < foot.getX() + LINES && stands;
            if (!LanderBlocks.is(level.getBlockState(pos)) || !(lines || near)) {
                continue;
            }
            if (pos.getY() == foot.getY() + 1 && (pos.getZ() - foot.getZ()) * side >= LAST_FOOT) {
                middle.add(pos.immutable());
            } else {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        return middle.get(middle.size() / 2);
    }
}
