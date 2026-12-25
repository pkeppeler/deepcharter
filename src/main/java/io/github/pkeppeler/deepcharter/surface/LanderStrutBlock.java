package io.github.pkeppeler.deepcharter.surface;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A strut of the crashed lander or a rail of the mast: a bar along its block, or across it from corner to corner at 45
 * degrees, so struts set corner to corner run on as one straight bar.
 */
final class LanderStrutBlock extends LanderBlock {
    /** The way a strut runs: the step from one block of it to the next. */
    enum Run implements StringRepresentable {
        X(1, 0, 0),
        Y(0, 1, 0),
        Z(0, 0, 1),
        UP_NORTH(0, 1, -1),
        UP_EAST(1, 1, 0),
        UP_SOUTH(0, 1, 1),
        UP_WEST(-1, 1, 0),
        SOUTH_EAST(1, 0, 1),
        NORTH_EAST(1, 0, -1);

        private final Vec3i step;

        Run(int x, int y, int z) {
            this.step = new Vec3i(x, y, z);
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The run whose step, either way along it, is {@code wanted}. */
        private static Run of(Vec3i wanted) {
            for (Run run : values()) {
                if (run.step.equals(wanted) || run.step.equals(wanted.multiply(-1))) {
                    return run;
                }
            }
            throw new IllegalArgumentException("no strut runs along " + wanted);
        }

        /** This run seen in a mirror. */
        private Run mirrored(Mirror mirror) {
            return switch (mirror) {
                case NONE -> this;
                case LEFT_RIGHT -> of(new Vec3i(step.getX(), step.getY(), -step.getZ()));
                case FRONT_BACK -> of(new Vec3i(-step.getX(), step.getY(), step.getZ()));
            };
        }

        /**
         * Its outline, {@code half} model units either side of the bar: two cells of the block's corners for a
         * diagonal.
         */
        private VoxelShape shape(int half) {
            int low = 8 - half;
            int high = 8 + half;
            int diagonals = Math.abs(step.getX()) + Math.abs(step.getY()) + Math.abs(step.getZ());
            if (diagonals == 1) {
                return bar(low, high, 0, 16, step);
            }
            VoxelShape both = Shapes.empty();
            for (int end : new int[] {0, 1}) {
                double[] from = new double[3];
                double[] to = new double[3];
                for (Direction.Axis axis : Direction.Axis.values()) {
                    int i = axis.ordinal();
                    int along = step.get(axis);
                    boolean far = along != 0 && along > 0 == (end == 1);
                    from[i] = along == 0 ? low : far ? 8 : 0;
                    to[i] = along == 0 ? high : far ? 16 : 8;
                }
                both = Shapes.or(both, Block.box(from[0], from[1], from[2], to[0], to[1], to[2]));
            }
            return both;
        }

        private static VoxelShape bar(int low, int high, int start, int end, Vec3i along) {
            return Block.box(
                    along.getX() == 0 ? low : start,
                    along.getY() == 0 ? low : start,
                    along.getZ() == 0 ? low : start,
                    along.getX() == 0 ? high : end,
                    along.getY() == 0 ? high : end,
                    along.getZ() == 0 ? high : end);
        }
    }

    enum Paint implements StringRepresentable {
        STEEL,
        RED,
        PALE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final EnumProperty<Run> RUN = EnumProperty.create("run", Run.class);
    private static final EnumProperty<Paint> PAINT = EnumProperty.create("paint", Paint.class);
    private static final BooleanProperty HEAVY = BooleanProperty.create("heavy");
    private static final int HEAVY_HALF = 4;
    private static final int LIGHT_HALF = 2;

    LanderStrutBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition
                .any()
                .setValue(RUN, Run.Y)
                .setValue(PAINT, Paint.STEEL)
                .setValue(HEAVY, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(RUN, PAINT, HEAVY);
    }

    /** The lander is built mirrored on the other side of the road. Nothing turns it, so there is no rotation. */
    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(RUN, state.getValue(RUN).mirrored(mirror));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(RUN).shape(state.getValue(HEAVY) ? HEAVY_HALF : LIGHT_HALF);
    }
}
