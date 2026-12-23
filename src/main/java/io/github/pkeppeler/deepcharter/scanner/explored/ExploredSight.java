package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What one player sees with their own eyes: the surfaces of the open space round them. A few rays leave the eyes each
 * tick, spread over the whole sphere, and each stops at the first block it cannot see past, so nothing behind a wall is
 * ever read into the map. Within {@value #NEAR} blocks the player makes out their surroundings in the dark;
 * further off a surface counts when the open block before it has light.
 */
final class ExploredSight {
    /** How far a surface is made out, in blocks. */
    private static final int RANGE = 48;

    /** How far off the dark hides nothing, so that a cave walked on foot is more than a trail. */
    private static final int NEAR = 8;

    private static final int RAYS_A_TICK = 64;

    /** The rays of a whole look round; a player who stays put is not looked for again after it. */
    private static final int RAYS = 4096;

    /** A step through the rays that shares no factor with their count, so each tick's rays spread over the sphere. */
    private static final int STRIDE = 1597;

    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    private BlockPos from = BlockPos.ZERO;
    private int cast = RAYS;

    void look(ExploredMap map, ServerPlayer player, long gameTime) {
        Vec3 eyes = player.getEyePosition();
        BlockPos at = BlockPos.containing(eyes);
        if (!at.equals(from)) {
            from = at;
            cast = 0;
        }
        if (cast >= RAYS) {
            return;
        }
        LoadedChunks blocks = new LoadedChunks(player.level());
        for (int i = 0; i < RAYS_A_TICK && cast < RAYS; i++) {
            // The game time carries the spread on while the player moves and the count starts over.
            ray(map, blocks, eyes, Math.floorMod((cast++ + gameTime * RAYS_A_TICK) * STRIDE, RAYS), gameTime);
        }
    }

    private static void ray(ExploredMap map, LoadedChunks blocks, Vec3 eyes, int ray, long gameTime) {
        double up = 1 - 2 * (ray + 0.5) / RAYS;
        double flat = Math.sqrt(1 - up * up);
        double turn = GOLDEN_ANGLE * ray;
        Vec3 way = new Vec3(Math.cos(turn) * flat, up, Math.sin(turn) * flat);
        BlockPos.MutableBlockPos pos = BlockPos.containing(eyes).mutable();
        // How far along the ray the next face on each axis lies, and how far apart they are. Going from face to face
        // visits every block the ray touches; a fixed step would slip past the corner of a wall into what it hides.
        Vec3 between = new Vec3(1 / Math.abs(way.x), 1 / Math.abs(way.y), 1 / Math.abs(way.z));
        double x = toFace(eyes.x, way.x) * between.x;
        double y = toFace(eyes.y, way.y) * between.y;
        double z = toFace(eyes.z, way.z) * between.z;
        boolean lit = lit(blocks, pos);
        double far;
        while ((far = Math.min(x, Math.min(y, z))) < RANGE) {
            if (x <= y && x <= z) {
                pos.move((int) Math.signum(way.x), 0, 0);
                x += between.x;
            } else if (y <= z) {
                pos.move(0, (int) Math.signum(way.y), 0);
                y += between.y;
            } else {
                pos.move(0, 0, (int) Math.signum(way.z));
                z += between.z;
            }
            if (!blocks.knows(pos)) {
                return;
            }
            BlockState state = blocks.getBlockState(pos);
            Reading seen = Reading.byEye(state);
            if (seen.kind() != Kind.OPEN) {
                if (lit || far <= NEAR) {
                    map.see(blocks.level().dimension(), pos, seen, gameTime);
                }
                if (state.canOcclude() || seen.kind() == Kind.LAVA) {
                    return;
                }
                continue;
            }
            boolean sky = blocks.isSky(pos);
            // Nothing but sky lies further up from the open air over the ground.
            if (sky && way.y >= 0) {
                return;
            }
            lit = lit(blocks, pos);
            if ((lit || far <= NEAR) && !sky) {
                map.see(blocks.level().dimension(), pos, seen, gameTime);
            }
        }
    }

    /** How much of a block lies between {@code from} and the face that a ray going {@code way} leaves it by. */
    private static double toFace(double from, double way) {
        double into = from - Math.floor(from);
        return way > 0 ? 1 - into : into;
    }

    private static boolean lit(LoadedChunks blocks, BlockPos pos) {
        return blocks.level().getMaxLocalRawBrightness(pos) > 0;
    }
}
