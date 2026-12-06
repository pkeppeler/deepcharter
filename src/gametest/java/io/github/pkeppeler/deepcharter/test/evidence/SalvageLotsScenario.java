package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "salvage-lots" (#1945, #1939), in the design tour's world. First a salvage crate on the open plain whose ground has
 * been dug out from under it, seen from the bottom of the hole ({@code crate-from-below}): the crate's floor and posts must be solid,
 * not open to the underside of its lid. Then six players sign on to one charter (the founder and five crew, approved), the camera
 * hovers round the yard ring so every patch of it ticks, and two stills look down on the yard: the whole ring round the colony
 * ({@code yard-ring}) and its northern arc ({@code yard-north}). Recorded on main for the before stills, where signing on brings no
 * lot, and on the branch, where each of the six brings 24 crates.
 */
public class SalvageLotsScenario extends EvidenceScenario {
    /** The middle of the yard ring, 100 to 160 blocks from the colony's centre at the origin (yard.json). */
    private static final int RING_MIDDLE = 130;
    /** The hover round the ring: this many points, each held this many ticks, low enough that the ring's chunks tick. */
    private static final int HOVER_POINTS = 8;

    private static final int HOVER_TICKS = 60;
    private static final int HOVER_HEIGHT = 12;
    /** Crew applying to the founder's charter, besides the founder: six players in all, the group the host sized the crates for. */
    private static final int CREW = 5;
    /** The hole dug under the crate: this deep below the ground, and this many blocks each way of it. */
    private static final int HOLE_DEPTH = 4;

    private static final int HOLE_HALF_WIDTH = 2;
    /** How high over the colony the camera looks down on the whole ring, and over the north arc for the near view. */
    private static final int RING_HEIGHT = 250;

    private static final int ARC_HEIGHT = 80;
    private static final int SETTLE_TICKS = 20;

    @Override
    protected String name() {
        return "salvage-lots";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            world.settleLimit(240);
            Vec3 plain = world.regolithPlain();
            BlockPos crate = BlockPos.containing(plain);
            world.serverDo(server -> digUnder(server.overworld(), crate));
            Vec3 crateFloor = Vec3.atBottomCenterOf(crate);
            world.view(0, crateFloor.add(1.2, -HOLE_DEPTH + 1.6, 1.2), crateFloor.add(0, 0.2, 0), SETTLE_TICKS);
            world.still("crate-from-below");
            world.serverDo(SalvageLotsScenario::signOnSix);
            for (int point = 0; point < HOVER_POINTS; point++) {
                double angle = 2 * Math.PI * point / HOVER_POINTS;
                int x = (int) Math.round(RING_MIDDLE * Math.cos(angle));
                int z = (int) Math.round(RING_MIDDLE * Math.sin(angle));
                int ground = world.serverGet(server -> ground(server.overworld(), x, z));
                Vec3 eye = new Vec3(x + 0.5, ground + HOVER_HEIGHT, z + 0.5);
                world.view(0, eye, eye.add(0, -HOVER_HEIGHT, 1), HOVER_TICKS);
            }
            int centre = world.serverGet(server -> ground(server.overworld(), 0, 0));
            world.view(0, new Vec3(0.5, centre + RING_HEIGHT, 0.5), new Vec3(0.5, centre, 1.5), SETTLE_TICKS);
            world.still("yard-ring");
            int north = world.serverGet(server -> ground(server.overworld(), 0, -RING_MIDDLE));
            world.view(
                    0,
                    new Vec3(0.5, north + ARC_HEIGHT, -RING_MIDDLE + 0.5),
                    new Vec3(0.5, north, -RING_MIDDLE + 1.5),
                    SETTLE_TICKS);
            world.still("yard-north");
            frame(context);
        });
    }

    private static int ground(ServerLevel level, int x, int z) {
        BlockPos column = new BlockPos(x, level.getMinY(), z);
        TextureTestWorld.loadChunks(level, column, 1);
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
    }

    /** A crate on the ground at {@code crate}, then a hole dug out from under it, so it stands on nothing over the hole. */
    private static void digUnder(ServerLevel level, BlockPos crate) {
        TextureTestWorld.loadChunks(level, crate, 1);
        for (int dx = -HOLE_HALF_WIDTH; dx <= HOLE_HALF_WIDTH; dx++) {
            for (int dz = -HOLE_HALF_WIDTH; dz <= HOLE_HALF_WIDTH; dz++) {
                for (int down = 1; down <= HOLE_DEPTH; down++) {
                    level.setBlock(crate.offset(dx, -down, dz), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                level.setBlock(
                        crate.offset(dx, -HOLE_DEPTH - 1, dz),
                        SurfaceBlocks.REGOLITH_ROCK.defaultBlockState(),
                        Block.UPDATE_ALL);
            }
        }
        level.setBlock(
                crate,
                SurfaceBlocks.SALVAGE_CRATE
                        .defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
    }

    /** The player founds a charter and five crew apply and are approved: six players signed on. */
    private static void signOnSix(MinecraftServer server) {
        UUID founder = server.getPlayerList().getPlayers().getFirst().getUUID();
        CharterId id = new CharterId(UUID.fromString("00000000-0000-4000-8000-000000001945"));
        Charters.found(server, founder, "Salvage Crew", id).ifPresent(refusal -> {
            throw new AssertionError("the charter was not founded: " + refusal);
        });
        for (int member = 0; member < CREW; member++) {
            UUID crew = UUID.nameUUIDFromBytes(("salvage-lots-crew-" + member).getBytes(StandardCharsets.UTF_8));
            Charters.apply(server, crew, id).ifPresent(refusal -> {
                throw new AssertionError("crew " + crew + " could not apply: " + refusal);
            });
            Charters.approve(server, founder, crew).ifPresent(refusal -> {
                throw new AssertionError("crew " + crew + " was not approved: " + refusal);
            });
        }
    }
}
