package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a crew has dug by a {@link Stage}: shafts as wide as the pods that dug them, from the dig ground down to where
 * the next dive begins, and the outposts they pass. Open air with bare walls, as a bore leaves it, with what would flow
 * in walled off ({@link RoomSeal}). The plan follows from the world's seed, the stage and the shaft's mouth alone, so a
 * world that stops half way goes on where it was.
 *
 * <p>A crew's first shaft is as wide as its Prospector and runs through the hall on layer 1's floor. A Badger is wider
 * than the pit in a hall's floor, so its shaft goes down beside that hall, drops into the one on layer 3's floor, and
 * goes on round it to the rock, or the crust, it dives through next.
 */
final class StageShaft {
    /** Blocks from the first shaft's middle to the Badger's, clear of the hall round the first. */
    private static final int BESIDE = 9;

    /** The layer from which only the Badger's shaft goes on, with the outpost on its floor at that shaft's foot. */
    private static final int BADGER_ALONE = 3;

    /** Blocks above a hall's floor at which a shaft goes round the hall, clear of its roof. */
    private static final int OVER_HALL = 9;

    /** Rows of a level passage: every pod's bore is three high. */
    private static final int PASSAGE_ROWS = 3;

    /** Along a wreck's skid from the wreck to where its scar is open floor, and to the rock past its end. */
    private static final int SCAR_FLOOR = 13;

    private static final int PAST_SCAR = 25;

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

    /** Where the first shaft's mouth goes round {@code yard}: back from it when a second one lies beside. */
    static BlockPos mouth(BlockPos yard, StageKits.Kit kit) {
        boolean badger =
                kit.pods().stream().anyMatch(rig -> rig.chassis().boreWidth() > Chassis.PROSPECTOR.boreWidth());
        return badger ? yard.offset(0, 0, -BESIDE / 2) : yard;
    }

    /** The pieces, in the order they are dug, with the first shaft's mouth in the pad's ground at {@code mouth}. */
    static List<Step> plan(ServerLevel level, Stage stage, StageKits.Kit kit, BlockPos mouth) {
        List<Step> steps = new ArrayList<>();
        int widest = kit.pods().stream()
                .mapToInt(rig -> rig.chassis().boreWidth())
                .max()
                .orElseThrow();
        int first = Math.min(widest, Chassis.PROSPECTOR.boreWidth());
        boolean second = widest > first;
        int down = stage.bottom() ? stage.layer() : stage.layer() - 1;
        int foot = foot(level, stage);
        // Past layer 2 the crew follows its Badger.
        int firstDown = second ? BADGER_ALONE - 1 : down;
        int from = mouth.getY();
        for (int layer = 1; layer <= firstDown; layer++) {
            boolean stops = layer == down;
            int to = stops ? foot : crustTop(layer) + 1;
            steps.add(shaft(mouth, first, from, to));
            if (OutpostBuilder.takesKit(layer) && !(stops && stage.bottom())) {
                steps.add(new Step.Hall(mouth.atY(crustTop(layer))));
            }
            from = to - 1;
        }
        if (second) {
            badger(steps, mouth.offset(0, 0, BESIDE), widest, foot);
        }
        if (stage == Stage.WRECK_FOUND) {
            LayerStructures.prospector(level).ifPresent(site -> toWreck(steps, mouth.atY(foot), first, site));
        }
        return List.copyOf(steps);
    }

    private static void badger(List<Step> steps, BlockPos at, int width, int foot) {
        int floor = crustTop(BADGER_ALONE);
        steps.add(shaft(at, width, at.getY(), floor + 1));
        steps.add(new Step.Hall(at.atY(floor)));
        // Round the hall: along over its roof, and down beside it.
        BlockPos turn = at.atY(floor + OVER_HALL);
        BlockPos beside = turn.offset(BESIDE + 1, 0, 0);
        steps.add(passage(turn, beside, width));
        steps.add(shaft(beside, width, turn.getY() - 1, foot));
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
    static int foot(ServerLevel level, Stage stage) {
        if (stage == Stage.WRECK_FOUND) {
            return LayerStructures.prospector(level)
                    .map(site -> site.origin().getY())
                    .orElseGet(() -> zoneTop(stage));
        }
        return stage.bottom() ? zoneTop(stage) : crustTop(stage.layer() - 1) + 1;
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
        RoomSeal.seal(level, min, max);
        Optional<BlockPos> inTheWay = Optional.empty();
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(pos);
            if (isBuilt(level, pos, state)) {
                inTheWay = inTheWay.or(() -> Optional.of(pos.immutable()));
            } else if (!state.isAir()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        if (slab == cut.slabs() - 1) {
            LightSync.holdSendUntilLit(level, cut.min(), cut.max());
        }
        return inTheWay;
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
