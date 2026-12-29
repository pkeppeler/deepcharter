package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostFloor;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a crew has dug by a {@link Stage}: a shaft as wide as its widest pod, from the dig ground down to where
 * the next dive begins, and the outposts they pass. Open air with bare walls, as a bore leaves it, with what would flow
 * in walled off ({@link RoomSeal}). The plan follows from the world's seed, the stage and the shaft's mouth alone, so a
 * world that stops half way goes on where it was.
 *
 * <p>The shaft goes through the middle of each hall on its way. A Badger is wider than the pit there and takes the
 * hazard band round it too, as its own drill does ({@link OutpostFloor}).
 */
public final class StageShaft {
    /** Rows of a level passage: every pod's bore is three high. */
    private static final int PASSAGE_ROWS = 3;

    /** Along a wreck's skid from the wreck to where its scar is open floor, and to the rock past its end. */
    private static final int SCAR_FLOOR = 13;

    private static final int PAST_SCAR = 25;

    /** The light over each corner of the mouth's edge, as bright as a wall lamp's. */
    private static final int RIM_LIGHT = 14;

    /** One piece of the work. */
    sealed interface Step {
        /** Air from {@code min} to {@code max}, cut a slab at a time {@code toward} its far end. */
        record Cut(BlockPos min, BlockPos max, Direction toward) implements Step {
            @Override
            public int slabs() {
                return switch (toward.getAxis()) {
                    case X -> max.getX() - min.getX() + 1;
                    case Y -> max.getY() - min.getY() + 1;
                    case Z -> max.getZ() - min.getZ() + 1;
                };
            }

            @Override
            public BlockPos at(int slab) {
                BlockPos from = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE ? min : max;
                return from.relative(toward, slab);
            }
        }

        /** The painted edge in the pad's ground round the mouth of a shaft {@code width} wide. */
        record Rim(BlockPos mouth, int width) implements Step {
            @Override
            public int slabs() {
                return 1;
            }

            @Override
            public BlockPos at(int slab) {
                return mouth;
            }
        }

        /** The charter's outpost, its floor's middle at {@code floor}. */
        record Hall(BlockPos floor) implements Step {
            @Override
            public int slabs() {
                return 1;
            }

            @Override
            public BlockPos at(int slab) {
                return floor;
            }
        }

        int slabs();

        /** A block of the {@code slab}th slab, counted from 0. */
        BlockPos at(int slab);
    }

    private StageShaft() {}

    /** The pieces, in the order they are dug, with the shaft's mouth in the pad's ground at {@code mouth}. */
    static List<Step> plan(ServerLevel level, Stage stage, StageKits.Kit kit, BlockPos mouth) {
        List<Step> steps = new ArrayList<>();
        int width = kit.pods().stream()
                .mapToInt(rig -> rig.chassis().boreWidth())
                .max()
                .orElseThrow();
        int down = stage.bottom() ? stage.layer() : stage.layer() - 1;
        int foot = foot(level, stage);
        // First, while the ground in the middle still says what the pad's own is.
        steps.add(new Step.Rim(mouth, width));
        int from = mouth.getY();
        for (int layer = 1; layer <= down; layer++) {
            boolean stops = layer == down;
            int to = stops ? foot : crustTop(layer) + 1;
            steps.add(shaft(mouth, width, from, to));
            if (OutpostBuilder.takesKit(layer) && !(stops && stage.bottom())) {
                steps.add(new Step.Hall(mouth.atY(crustTop(layer))));
            }
            from = to - 1;
        }
        if (stage == Stage.WRECK_FOUND) {
            LayerStructures.prospector(level).ifPresent(site -> toWreck(steps, mouth.atY(foot), width, site));
        }
        return List.copyOf(steps);
    }

    /** From the foot of the shaft to the open floor before the wreck's nose, round the end of its scar. */
    private static void toWreck(List<Step> steps, BlockPos foot, int width, StructureSite site) {
        Direction along = site.alongZ() ? Direction.SOUTH : Direction.EAST;
        BlockPos end = site.origin().relative(along, PAST_SCAR);
        BlockPos corner = site.alongZ()
                ? new BlockPos(foot.getX(), foot.getY(), end.getZ())
                : new BlockPos(end.getX(), foot.getY(), foot.getZ());
        steps.add(passage(foot, corner, width));
        steps.add(passage(corner, end, width));
        steps.add(passage(end, site.origin().relative(along, SCAR_FLOOR), width));
    }

    /** The lowest row of air of the way down: over the crust into the stage's layer, or in its bottom zone. */
    public static int foot(ServerLevel level, Stage stage) {
        if (stage == Stage.WRECK_FOUND) {
            return LayerStructures.prospector(level)
                    .map(site -> site.origin().getY())
                    .orElseGet(() -> zoneTop(stage));
        }
        return stage.bottom() ? zoneTop(stage) : crustTop(stage.layer() - 1) + 1;
    }

    /** How far a pod falls from the pad to the shaft's foot. */
    static int drop(ServerLevel level, Stage stage, BlockPos mouth) {
        return mouth.getY() + 1 - foot(level, stage);
    }

    private static int zoneTop(Stage stage) {
        CampaignBands.Band band = CampaignBands.layer(stage.layer());
        return Zones.span(new LayerChain.Band(stage.layer(), band.minY(), band.height()), stage.zone())
                .high();
    }

    private static int crustTop(int layer) {
        return CampaignBands.layer(layer).minY() + CampaignBands.crustRows() - 1;
    }

    /** From a pod's middle block to the low side of its bore. */
    private static int low(int width) {
        return (width - 1) / 2;
    }

    private static Step shaft(BlockPos middle, int width, int top, int bottom) {
        BlockPos min = middle.offset(-low(width), 0, -low(width)).atY(bottom);
        return new Step.Cut(min, min.offset(width - 1, top - bottom, width - 1), Direction.DOWN);
    }

    /** A level way {@code width} wide from {@code a} to {@code b}, which share a row and a column or a line. */
    private static Step passage(BlockPos a, BlockPos b, int width) {
        BlockPos low = BlockPos.min(a, b).offset(-low(width), 0, -low(width));
        BlockPos high = BlockPos.max(a, b).offset(width - 1 - low(width), PASSAGE_ROWS - 1, width - 1 - low(width));
        Direction toward = a.getX() == b.getX()
                ? (b.getZ() > a.getZ() ? Direction.SOUTH : Direction.NORTH)
                : (b.getX() > a.getX() ? Direction.EAST : Direction.WEST);
        return new Step.Cut(low, high, toward);
    }

    /** Whether nothing the Company or a player built, or the world drew, stands in the way of the shafts. */
    static boolean clear(ServerLevel level, List<Step> steps) {
        for (Step step : steps) {
            if (step instanceof Step.Cut cut
                    && cut.toward() == Direction.DOWN
                    && BlockPos.betweenClosedStream(cut.min(), cut.max())
                            .anyMatch(pos -> isBuilt(level, pos, level.getBlockState(pos)))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBuilt(ServerLevel level, BlockPos pos, BlockState state) {
        // Company rock stops a drill, and a crew sets a charge to it.
        return state.hasBlockEntity()
                || (state.getDestroySpeed(level, pos) < 0
                        && !state.is(HazardBlocks.COMPANY_ROCK)
                        && CampaignBands.LAYERS.stream()
                                .noneMatch(band -> pos.getY() >= band.minY()
                                        && pos.getY() < band.minY() + CampaignBands.crustRows()));
    }

    /**
     * Paints the ring of ground round a mouth to come, flush, so that a pod drives over it: the hazard band, and at the
     * corners the luminous one with a light over it. Only the pad's own ground is painted, and nothing once the mouth
     * is dug: a tick that fails later runs this again.
     */
    static void pave(ServerLevel level, Step.Rim rim) {
        BlockState ground = level.getBlockState(rim.mouth());
        if (ground.isAir()) {
            return;
        }
        BlockPos low = rim.mouth().offset(-low(rim.width()) - 1, 0, -low(rim.width()) - 1);
        int far = rim.width() + 1;
        for (BlockPos pos : BlockPos.betweenClosed(low, low.offset(far, 0, far))) {
            boolean edgeX = pos.getX() == low.getX() || pos.getX() == low.getX() + far;
            boolean edgeZ = pos.getZ() == low.getZ() || pos.getZ() == low.getZ() + far;
            if ((!edgeX && !edgeZ) || !level.getBlockState(pos).equals(ground)) {
                continue;
            }
            boolean corner = edgeX && edgeZ;
            Block paint = corner ? ColonyKit.LUME_BAND : ColonyKit.HAZARD_BAND;
            level.setBlock(pos, paint.defaultBlockState(), Block.UPDATE_CLIENTS);
            if (corner && level.getBlockState(pos.above()).isAir()) {
                level.setBlock(
                        pos.above(),
                        Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, RIM_LIGHT),
                        Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Digs the {@code slab}th slab of {@code cut}, whose chunks are loaded, and answers the first built block it left
     * in the way.
     */
    static Optional<BlockPos> dig(ServerLevel level, Step.Cut cut, int slab) {
        BlockPos at = cut.at(slab);
        BlockPos min = cut.min();
        BlockPos max = cut.max();
        switch (cut.toward().getAxis()) {
            case X -> {
                min = new BlockPos(at.getX(), min.getY(), min.getZ());
                max = new BlockPos(at.getX(), max.getY(), max.getZ());
            }
            case Y -> {
                min = min.atY(at.getY());
                max = max.atY(at.getY());
            }
            case Z -> {
                min = new BlockPos(min.getX(), min.getY(), at.getZ());
                max = new BlockPos(max.getX(), max.getY(), at.getZ());
            }
        }
        List<BlockPos> cells =
                BlockPos.betweenClosedStream(min, max).map(BlockPos::immutable).toList();
        boolean band = OutpostFloor.opensFor(level, cells);
        RoomSeal.seal(level, min, max);
        Optional<BlockPos> inTheWay = Optional.empty();
        for (BlockPos pos : cells) {
            BlockState state = level.getBlockState(pos);
            if (isBuilt(level, pos, state)) {
                inTheWay = inTheWay.or(() -> Optional.of(pos));
            } else if (!state.isAir()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        if (band) {
            OutpostFloor.repaintBand(level, cells);
        }
        if (slab == cut.slabs() - 1) {
            LightSync.holdSendUntilLit(level, cut.min(), cut.max());
        }
        return inTheWay;
    }

    /**
     * Lays slag brick wherever the shell of {@code charter}'s new hall is short of what its depth asks, as its crew
     * would have by now: the rock and the crust a kit leaves in the middle of its ceiling and floor. A suit then rests
     * in it, and a pod drills on through the brick.
     */
    static void patch(ServerLevel level, CharterId charter, Step.Hall hall) {
        int layer = LayerChain.layerAt(level, hall.floor().getY()).orElseThrow().layer();
        OutpostData.Outpost outpost =
                OutpostData.get(level.getServer()).of(charter, layer).orElseThrow();
        OutpostHabitability.requiredAt(level, outpost).ifPresent(asked -> {
            for (BlockPos pos : OutpostHabitability.shortBlocks(level, outpost, asked)) {
                level.setBlock(pos, SlagBrick.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        });
    }

    /** The step a dig of {@code dug} slabs is at, and the slab of it; empty once all of {@code steps} are dug. */
    static Optional<Place> placeOf(List<Step> steps, int dug) {
        int left = dug;
        for (Step step : steps) {
            if (left < step.slabs()) {
                return Optional.of(new Place(step, left));
            }
            left -= step.slabs();
        }
        return Optional.empty();
    }

    record Place(Step step, int slab) {}
}
