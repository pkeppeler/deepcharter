package io.github.pkeppeler.deepcharter.client.layer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * The look of layer 3's rock where it is open (#504, ADR 0259): hexagonal columns on every side that faces air, water
 * or anything else but lava that does not fill its cell, standing in front of a dark body that nothing shows through.
 * A shaft shows them as a cavern does, because the rock's sections are drawn again when a block beside it goes: no
 * block of the world changes.
 *
 * <p>The body fills the cell but for a groove, {@code groove} deep, at each open side, so it is flush with the rock it
 * touches and a wall one block thick is as closed as a cube. A groove goes on into the next block's where that is open
 * to the same side, and ends at a wall otherwise: the neighbour there leaves out the face it has towards a full cube.
 * Where two open sides meet at an edge that more rock stands across, a post fills the groove's corner, or the two would
 * part along that edge. A block that fills only part of its cell, as a slab does, leaves out its face against the
 * rock: the rock draws it, or the groove would show into that block. The columns keep only the faces that look towards
 * an open side, and, where a look goes round the body and the column has a cross-joint, their level faces too (#2510):
 * the drums stand off each other there. Rock with no open side and no lava beside it draws nothing.
 */
final class ColumnFacesModel implements BlockStateModel {
    private static final Direction[] SIDES = Direction.values();
    /** How far a face's direction may be off a right angle and still count as at one. */
    private static final float TOWARDS = 0.01f;

    private static final float CELL = 16f;

    private static final int NORTH_OR_SOUTH = bit(Direction.NORTH) | bit(Direction.SOUTH);
    private static final int WEST_OR_EAST = bit(Direction.WEST) | bit(Direction.EAST);
    /** How far inside the cell a level face lies at least to be a cross-joint's, not an end of the column. */
    private static final float INSIDE = 0.1f;

    private final BlockStateModel plain;
    private final BlockStateModel columns;
    private final Material.Baked body;
    private final float groove;

    private ColumnFacesModel(BlockStateModel plain, BlockStateModel columns, Material.Baked body, float groove) {
        this.plain = plain;
        this.columns = columns;
        this.body = body;
        this.groove = groove;
    }

    static void init() {
        CustomUnbakedBlockStateModel.register(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "column_faces"), Unbaked.CODEC);
    }

    /**
     * The model as a blockstate names it: {@code plain}, the block outside layer 3's rows and its particles, {@code
     * columns}, the columns, {@code body}, the texture behind them, and {@code groove}, how many pixels behind an open
     * side the body stands: past the columns' flat sides, short of the cell's middle.
     *
     * <p>The breaking overlay and a block a piston moves or that falls are drawn with nothing round them, so as a whole
     * column that stands alone. The overlay is drawn at the block's own place, where that is the very column the world
     * shows, so the cracks lie on it.
     */
    record Unbaked(BlockStateModel.Unbaked plain, BlockStateModel.Unbaked columns, Material body, float groove)
            implements CustomUnbakedBlockStateModel, ModelDebugName {
        static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        BlockStateModel.Unbaked.CODEC.fieldOf("plain").forGetter(Unbaked::plain),
                        BlockStateModel.Unbaked.CODEC.fieldOf("columns").forGetter(Unbaked::columns),
                        Material.CODEC.fieldOf("body").forGetter(Unbaked::body),
                        Codec.floatRange(0f, CELL / 2 - 1).fieldOf("groove").forGetter(Unbaked::groove))
                .apply(instance, Unbaked::new));

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            return new ColumnFacesModel(
                    plain.bake(baker), columns.bake(baker), baker.materials().get(body, this), groove / CELL);
        }

        @Override
        public String debugName() {
            return "deepcharter:column_faces";
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            plain.resolveDependencies(resolver);
            columns.resolveDependencies(resolver);
        }
    }

    @Override
    public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        plain.collectParts(random, parts);
    }

    @Override
    public Material.Baked particleMaterial() {
        return plain.particleMaterial();
    }

    @Override
    public int materialFlags() {
        return plain.materialFlags() | columns.materialFlags();
    }

    @Override
    public void emitQuads(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            Predicate<@Nullable Direction> cullTest) {
        if (!isColumned(state, pos)) {
            plain.emitQuads(emitter, level, pos, state, random, cullTest);
            return;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int open = 0;
        int lava = 0;
        int partial = 0;
        for (Direction side : SIDES) {
            BlockState beside = level.getBlockState(at.setWithOffset(pos, side));
            if (isLava(beside)) {
                lava |= bit(side);
            } else if (isOpen(beside, at)) {
                open |= bit(side);
                // Air, water and what a block entity draws have no model to take a face from.
                if (beside.getRenderShape() == RenderShape.MODEL
                        && !Block.shouldRenderFace(beside, state, side.getOpposite())) {
                    partial |= bit(side);
                }
            }
        }
        if ((open | lava) == 0) {
            return;
        }
        int[] light = new int[SIDES.length];
        for (Direction side : SIDES) {
            if (has(open | lava, side)) {
                light[side.ordinal()] = LightCoordsUtil.getLightCoords(level, at.setWithOffset(pos, side));
            }
        }
        for (Direction side : SIDES) {
            if (has(partial, side)) {
                neighboursFace(emitter, level, pos, side, random, light[side.ordinal()]);
            }
        }
        int cast = ARGB.opaque(RockTint.columnCast(pos.getY())); // colour-ok: a rock tint
        emitter.pushTransform(quad -> {
            quad.multiplyColor(cast);
            return true;
        });
        for (Direction side : SIDES) {
            if (has(lava, side)) {
                face(emitter, side, new float[3], new float[] {1f, 1f, 1f}, light[side.ordinal()]);
            }
        }
        if (open != 0) {
            int sides = open;
            // One look for a whole column of blocks, or each would turn and shift its own piece and a wall seen from
            // above would read as loose shards.
            long look = state.getSeed(pos.atY(0));
            // Open on a side of each level axis, as a pillar, a wall's end or an outside corner is, the body is no
            // plate that a look through a ledge ends on: it goes round it. Such a rock keeps the ledges where the
            // drums of a column with a cross-joint stand off each other, at the joint and at the block's ends (#2510).
            boolean ledged = (sides & NORTH_OR_SOUTH) != 0
                    && (sides & WEST_OR_EAST) != 0
                    && hasCrossJoint(emitter, level, pos, state, random, look, cullTest);
            emitter.pushTransform(quad -> facesOpen(quad, sides, light, ledged));
            random.setSeed(look);
            columns.emitQuads(emitter, level, pos, state, random, cullTest);
            emitter.popTransform();
            body(emitter, level, pos, state, open, light);
        }
        emitter.popTransform();
    }

    /** Whether the column of {@code look} is cut across inside the block. Draws nothing. */
    private boolean hasCrossJoint(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            long look,
            Predicate<@Nullable Direction> cullTest) {
        boolean[] found = new boolean[1];
        emitter.pushTransform(quad -> {
            found[0] |= isLevel(quad.faceNormal()) && quad.y(0) > INSIDE && quad.y(0) < 1 - INSIDE;
            return false;
        });
        random.setSeed(look);
        columns.emitQuads(emitter, level, pos, state, random, cullTest);
        emitter.popTransform();
        return found[0];
    }

    private static boolean isLevel(Vector3fc normal) {
        return Math.abs(normal.y()) > 1 - TOWARDS;
    }

    /**
     * Whether a block is rock drawn in columns: the generated lining wherever it stands, and the core in layer 3's own
     * rows. The beds of it in layer 4's top are plain, and so is a core built with elsewhere.
     */
    private static boolean isColumned(BlockState state, BlockPos pos) {
        return state.is(LayerBlocks.COLUMNAR_BASALT)
                || (state.is(LayerBlocks.BASALT_CORE)
                        && pos.getY() >= CampaignBands.LAYER_3.minY()
                        && pos.getY() <= CampaignBands.LAYER_3.maxY());
    }

    /** Draws the face that the block at {@code side} of {@code pos} leaves out against this rock (#2494). */
    private static void neighboursFace(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            Direction side,
            RandomSource random,
            int light) {
        BlockPos next = pos.relative(side);
        BlockState beside = level.getBlockState(next);
        Direction towards = side.getOpposite();
        Minecraft client = Minecraft.getInstance();
        emitter.pushTransform(quad -> {
            if (quad.cullFace() != towards) {
                return false;
            }
            if (quad.tintIndex() >= 0) {
                // Left to the game, the index would be read as this rock's tint.
                BlockTintSource tint = client.getBlockColors().getTintSource(beside, quad.tintIndex());
                if (tint != null) {
                    int own = tint.colorInWorld(beside, level, next);
                    quad.multiplyColor(ARGB.opaque(own)); // colour-ok: the block's own tint
                }
                quad.tintIndex(-1);
            }
            quad.translate(side.getStepX(), side.getStepY(), side.getStepZ())
                    .cullFace(null)
                    .ambientOcclusion(TriState.FALSE)
                    .minLightmap(light);
            return true;
        });
        random.setSeed(beside.getSeed(next));
        client.getModelManager()
                .getBlockStateModelSet()
                .get(beside)
                .emitQuads(emitter, level, next, beside, random, face -> face != towards);
        emitter.popTransform();
    }

    /** Whether a rock's side towards {@code pos} can be seen from there. */
    private static boolean isOpen(BlockAndTintGetter level, BlockPos pos) {
        return isOpen(level.getBlockState(pos), pos);
    }

    private static boolean isOpen(BlockState state, BlockPos pos) {
        return !state.isSolidRender() && !isColumned(state, pos) && !isLava(state);
    }

    /**
     * A lava source hides the rock it lies against but for a slit over it, flowing lava less of it, and most of the
     * layer's is buried: a rock's body is flush to it, one whole face.
     */
    private static boolean isLava(BlockState state) {
        return state.is(Blocks.LAVA);
    }

    /**
     * Keeps a column's face that can be seen from an open side, and gives it the light of the side it looks to most:
     * a flank that does not look away from the side, since the columns of a floor show theirs down the grooves, and
     * an end that looks to it. A ledged rock also keeps its level faces.
     */
    private static boolean facesOpen(MutableQuadView quad, int open, int[] light, boolean ledged) {
        Vector3fc normal = quad.faceNormal();
        float most = Math.abs(normal.y()) > TOWARDS ? TOWARDS : -TOWARDS;
        Direction towards = null;
        for (Direction side : SIDES) {
            float faces = normal.x() * side.getStepX() + normal.y() * side.getStepY() + normal.z() * side.getStepZ();
            if (has(open, side) && faces > most) {
                most = faces;
                towards = side;
            }
        }
        int lit;
        if (towards != null) {
            lit = light[towards.ordinal()];
        } else if (ledged && isLevel(normal)) {
            lit = 0;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                lit = LightCoordsUtil.max(lit, light[side.ordinal()]);
            }
        } else {
            return false;
        }
        // Occlusion is read from the block's own cell, which is rock: it would turn every flank black.
        quad.ambientOcclusion(TriState.FALSE).minLightmap(lit);
        return true;
    }

    private void body(
            QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, int open, int[] light) {
        // The body's box, by axis: its low and its high face.
        float[] low = new float[3];
        float[] high = new float[3];
        for (Direction.Axis axis : Direction.Axis.VALUES) {
            low[axis.ordinal()] = has(open, axis.getNegative()) ? groove : 0f;
            high[axis.ordinal()] = has(open, axis.getPositive()) ? 1 - groove : 1f;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Direction side : SIDES) {
            if (!has(open, side)) {
                continue;
            }
            int lit = light[side.ordinal()];
            face(emitter, side, low, high, lit);
            for (Direction across : SIDES) {
                if (across.getAxis() == side.getAxis()) {
                    continue;
                }
                if (!has(open, across)) {
                    if (grooveEnds(level, at.setWithOffset(pos, across), side, state)) {
                        end(emitter, side, across, low, high, lit);
                    }
                } else if (side.ordinal() < across.ordinal()
                        && !isOpen(level, at.setWithOffset(pos, side).move(across))) {
                    post(emitter, side, across, open, light);
                }
            }
        }
    }

    /**
     * Whether the groove at the open {@code side} of a rock in {@code state} needs a wall at the closed neighbour
     * {@code next}: not where the neighbour's own groove goes on, nor where the neighbour draws its face, which a full
     * cube does towards a rock that does not hide it. Lava is lower than its cell, so a groove always ends there.
     */
    private static boolean grooveEnds(
            BlockAndTintGetter level, BlockPos.MutableBlockPos next, Direction side, BlockState state) {
        if (isColumned(level.getBlockState(next), next)) {
            return !isOpen(level, next.move(side));
        }
        return state.isSolidRender() || isLava(level.getBlockState(next));
    }

    /** The wall that ends the groove at {@code side} on the cell's {@code across} face, looking into the cell. */
    private void end(QuadEmitter emitter, Direction side, Direction across, float[] low, float[] high, int light) {
        float[] from = low.clone();
        float[] to = high.clone();
        span(side, from, to, groove);
        // Two grooves that meet on this face would both cover their corner: the lower axis takes it.
        for (Direction.Axis axis : Direction.Axis.VALUES) {
            if (axis != side.getAxis()
                    && axis != across.getAxis()
                    && side.getAxis().ordinal() < axis.ordinal()) {
                from[axis.ordinal()] = 0f;
                to[axis.ordinal()] = 1f;
            }
        }
        span(across, from, to, 0f);
        face(emitter, across.getOpposite(), from, to, light);
    }

    /** The post in the corner of the grooves at {@code a} and {@code b}, as long as the cell. */
    private void post(QuadEmitter emitter, Direction a, Direction b, int open, int[] light) {
        float[] from = {0f, 0f, 0f};
        float[] to = {1f, 1f, 1f};
        span(a, from, to, groove);
        span(b, from, to, groove);
        face(emitter, a, from, to, light[a.ordinal()]);
        face(emitter, b, from, to, light[b.ordinal()]);
        face(emitter, a.getOpposite(), from, to, light[b.ordinal()]);
        face(emitter, b.getOpposite(), from, to, light[a.ordinal()]);
        for (Direction end : SIDES) {
            if (end.getAxis() != a.getAxis() && end.getAxis() != b.getAxis() && has(open, end)) {
                face(emitter, end, from, to, light[end.ordinal()]);
            }
        }
    }

    /** Sets a box's extent along {@code side}'s axis to reach from that side to {@code depth} behind it. */
    private static void span(Direction side, float[] from, float[] to, float depth) {
        int axis = side.getAxis().ordinal();
        boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        from[axis] = positive ? 1 - depth : 0f;
        to[axis] = positive ? 1f : depth;
    }

    /** Draws the {@code side} face of the box in the body's texture, lit as the open cell it is seen from. */
    private void face(QuadEmitter emitter, Direction side, float[] from, float[] to, int light) {
        int axis = side.getAxis().ordinal();
        boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        float depth = positive ? 1 - to[axis] : from[axis];
        switch (side) {
            case DOWN -> emitter.square(side, from[0], from[2], to[0], to[2], depth);
            case UP -> emitter.square(side, from[0], 1 - to[2], to[0], 1 - from[2], depth);
            case NORTH -> emitter.square(side, 1 - to[0], from[1], 1 - from[0], to[1], depth);
            case SOUTH -> emitter.square(side, from[0], from[1], to[0], to[1], depth);
            case WEST -> emitter.square(side, from[2], from[1], to[2], to[1], depth);
            case EAST -> emitter.square(side, 1 - to[2], from[1], 1 - from[2], to[1], depth);
        }
        // The faces lie inside the cell or look into it, so none is ever culled by a neighbour.
        emitter.cullFace(null)
                .color(-1, -1, -1, -1)
                .materialBake(body, MutableQuadView.BAKE_LOCK_UV)
                .ambientOcclusion(TriState.FALSE)
                .minLightmap(light);
        emitter.emit();
    }

    private static int bit(Direction side) {
        return 1 << side.ordinal();
    }

    private static boolean has(int sides, Direction side) {
        return (sides & bit(side)) != 0;
    }
}
