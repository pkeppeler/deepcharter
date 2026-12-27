package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.layer.ReadsLight;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What one player sees with their own eyes: the surfaces of the open space round them. A few rays leave the eyes each
 * tick, spread over the whole sphere, and each stops at the first block it cannot see past, so nothing behind a wall is
 * ever read into the map. A surface counts when the open block before it has
 * light. Within {@value #NEAR} blocks the player makes out their surroundings in the dark too, but only space from
 * rock: an ore or a find they could not see is remembered as plain rock ({@link Reading#inTheDark}).
 *
 * <p>The rays go through the squares of a grid on the six faces of a cube round the eyes. At {@value #COARSE_REACH}
 * blocks two neighbours are a block apart. A ray that shows something farther off is followed by the eight others of
 * its square, a third as far apart, so at {@value #RANGE} blocks neighbours are a block apart too, and a far wall is
 * not a set of spikes.
 */
final class ExploredSight {
    /** How far a surface is made out, in blocks. */
    private static final int RANGE = 48;

    /** How far off the dark hides nothing, so that a cave walked on foot is more than a trail. */
    private static final int NEAR = 8;

    /** The squares along a face's side: two blocks of face for each block of distance, over a block a square. */
    private static final int SQUARES = 32;

    private static final int COARSE_REACH = SQUARES / 2;

    /** The rays along a square's side when it is looked at closely. */
    private static final int FINE = RANGE / COARSE_REACH;

    private static final int FACES = 6;
    private static final int ALL_SQUARES = FACES * SQUARES * SQUARES;

    /** A step through the squares that shares no factor with their count, so a tick's rays spread over the sphere. */
    private static final int STRIDE = 2437;

    private static final int RAYS_A_TICK = 192;

    private BlockPos from = BlockPos.ZERO;

    /** The squares looked at since the player came to {@link #from}; one who stays put is done after all of them. */
    private int looked = ALL_SQUARES;

    /** The next square in the walk over them, which goes on while the player moves. */
    private int next;

    /** The square looked at closely, and its next ray; {@link #FINE} squared when none is. */
    private int close;

    private int closeRay = FINE * FINE;

    @ReadsLight
    void look(ExploredMap map, ServerPlayer player, long gameTime) {
        Vec3 eyes = player.getEyePosition();
        BlockPos at = BlockPos.containing(eyes);
        if (!at.equals(from)) {
            from = at;
            looked = 0;
        }
        LoadedChunks blocks = new LoadedChunks(player.level());
        for (int i = 0; i < RAYS_A_TICK; i++) {
            if (closeRay < FINE * FINE) {
                // The middle one is the ray that was cast first.
                if (closeRay != FINE * FINE / 2) {
                    ray(map, blocks, eyes, way(close, closeRay % FINE, closeRay / FINE), gameTime);
                }
                closeRay++;
            } else if (looked < ALL_SQUARES) {
                looked++;
                next = (next + STRIDE) % ALL_SQUARES;
                if (ray(map, blocks, eyes, way(next, FINE / 2, FINE / 2), gameTime) > COARSE_REACH) {
                    close = next;
                    closeRay = 0;
                }
            } else {
                return;
            }
        }
    }

    /** The way from the eyes through the ray ({@code column}, {@code row}) of {@code square}, one block long. */
    private static Vec3 way(int square, int column, int row) {
        double across = side(square % SQUARES, column);
        double down = side(square / SQUARES % SQUARES, row);
        Vec3 way = switch (square / (SQUARES * SQUARES)) {
            case 0 -> new Vec3(1, down, across);
            case 1 -> new Vec3(-1, down, across);
            case 2 -> new Vec3(across, 1, down);
            case 3 -> new Vec3(across, -1, down);
            case 4 -> new Vec3(across, down, 1);
            default -> new Vec3(across, down, -1);
        };
        return way.normalize();
    }

    /** Where a ray lies along a face's side, from -1 to 1. */
    private static double side(int square, int ray) {
        return 2 * (square + (ray + 0.5) / FINE) / SQUARES - 1;
    }

    /** Casts one ray, and answers how far off the farthest block lies that it showed. */
    @ReadsLight
    private static double ray(ExploredMap map, LoadedChunks blocks, Vec3 eyes, Vec3 way, long gameTime) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(eyes).mutable();
        // How far along the ray the next face on each axis lies, and how far apart they are. Going from face to face
        // visits every block the ray touches; a fixed step would slip past the corner of a wall into what it hides.
        Vec3 between = new Vec3(1 / Math.abs(way.x), 1 / Math.abs(way.y), 1 / Math.abs(way.z));
        double x = toFace(eyes.x, way.x) * between.x;
        double y = toFace(eyes.y, way.y) * between.y;
        double z = toFace(eyes.z, way.z) * between.z;
        boolean lit = lit(blocks, pos);
        double shown = 0;
        for (double far = Math.min(x, Math.min(y, z)); far < RANGE; far = Math.min(x, Math.min(y, z))) {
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
                return shown;
            }
            BlockState state = blocks.getBlockState(pos);
            Reading seen = Reading.byEye(state);
            if (seen.kind() != Kind.OPEN) {
                if (lit || far <= NEAR) {
                    shown = far;
                    remember(map, blocks, pos, state, lit, gameTime);
                }
                if (state.canOcclude() || seen.kind() == Kind.LAVA) {
                    return shown;
                }
                continue;
            }
            boolean sky = blocks.isSky(pos);
            // Nothing but sky lies further up from the open air over the ground.
            if (sky && way.y >= 0) {
                return shown;
            }
            lit = lit(blocks, pos);
            if ((lit || far <= NEAR) && !sky) {
                shown = far;
                remember(map, blocks, pos, state, lit, gameTime);
            }
        }
        return shown;
    }

    private static void remember(
            ExploredMap map, LoadedChunks blocks, BlockPos pos, BlockState state, boolean lit, long gameTime) {
        if (lit) {
            map.see(blocks.level().dimension(), pos, Reading.byEye(state), gameTime);
        } else {
            map.feel(blocks.level().dimension(), pos, Reading.inTheDark(state), gameTime);
        }
    }

    /** How much of a block lies between {@code from} and the face that a ray going {@code way} leaves it by. */
    private static double toFace(double from, double way) {
        double into = from - Math.floor(from);
        return way > 0 ? 1 - into : into;
    }

    @ReadsLight
    private static boolean lit(LoadedChunks blocks, BlockPos pos) {
        return blocks.level().getMaxLocalRawBrightness(pos) > 0;
    }
}
