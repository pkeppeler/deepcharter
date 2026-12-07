package io.github.pkeppeler.deepcharter.client.colony;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState.ChestMaterialType;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Draws the vanilla chest as the Company supply crate (#1421, ADR 0134): a framed freight crate whose twin doors swing
 * out on hinges at its front corners as the chest opens, with cargo inside. Vanilla draws the chest's lid by code, so
 * the crate needs a renderer of its own; it draws three block models (the body and each door) that the mod's resource
 * pack holds, so the art is ordinary model JSON and the chest item draws the same models.
 *
 * <p>It takes over the vanilla chest's block entity type only for the plain chest (and its Christmas look): a copper
 * chest, which shares the type, is drawn by vanilla's renderer, as is the trapped chest, which has a type of its own.
 *
 * <p>A double chest is one crate two blocks long (#1842). Each half draws its own half of it, a body open at the join
 * and one long door hinged at its outer corner, so the two doors meet in the middle. A half is culled, lit and cracked
 * as a block of its own, as vanilla's halves are; vanilla's extraction already gives both halves the pair's openness
 * and brightness, so the crate opens and lights as one.
 */
public final class SupplyCrateRenderer implements BlockEntityRenderer<ChestBlockEntity, ChestRenderState> {
    static final ExtraModelKey<BlockStateModel> BODY = ExtraModelKey.create(() -> "supply crate body");
    static final ExtraModelKey<BlockStateModel> WEST_DOOR = ExtraModelKey.create(() -> "supply crate west door");
    static final ExtraModelKey<BlockStateModel> EAST_DOOR = ExtraModelKey.create(() -> "supply crate east door");
    /** The double crate's halves, each drawn facing north: the west is the chest's left half, the east its right. */
    static final ExtraModelKey<BlockStateModel> DOUBLE_WEST =
            ExtraModelKey.create(() -> "supply crate double west half");

    static final ExtraModelKey<BlockStateModel> DOUBLE_EAST =
            ExtraModelKey.create(() -> "supply crate double east half");
    static final ExtraModelKey<BlockStateModel> LONG_WEST_DOOR =
            ExtraModelKey.create(() -> "supply crate long west door");
    static final ExtraModelKey<BlockStateModel> LONG_EAST_DOOR =
            ExtraModelKey.create(() -> "supply crate long east door");
    /** How far a door swings out when the chest is fully open, in degrees: a little past square to the front. */
    static final float DOOR_SWING_DEGREES = 105f;
    /** The doors' hinges, in model units from the block's north west corner: its front corners, at the door's front. */
    private static final float WEST_HINGE_X = 3f / 16f;

    private static final float EAST_HINGE_X = 13f / 16f;
    private static final float HINGE_Z = 1.5f / 16f;
    private static final long PART_SEED = 42L;
    private static final int[] NO_TINTS = new int[0];

    private final ChestRenderer<ChestBlockEntity> vanilla;
    /** Each part's models, collected once per resource load: a load bakes new models, which collect afresh. */
    private final Map<Part, Collected> collected = new EnumMap<>(Part.class);

    public SupplyCrateRenderer(BlockEntityRendererProvider.Context context) {
        this.vanilla = new ChestRenderer<>(context);
    }

    /** Loads the crate's three models, which no blockstate names, into the model manager. */
    static void registerModels() {
        ModelLoadingPlugin.register(plugin -> {
            plugin.addModel(BODY, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate")));
            plugin.addModel(WEST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_west")));
            plugin.addModel(EAST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_east")));
            plugin.addModel(DOUBLE_WEST, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_double_west")));
            plugin.addModel(DOUBLE_EAST, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_double_east")));
            plugin.addModel(
                    LONG_WEST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_long_west")));
            plugin.addModel(
                    LONG_EAST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_long_east")));
        });
    }

    private static Identifier model(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "block/" + name);
    }

    /**
     * How far a door has swung, in degrees, at the chest's openness (0 shut, 1 open): eased like vanilla's lid, fast
     * at first and slowing to a stop.
     */
    static float doorAngle(float openness) {
        float shut = 1f - openness;
        return (1f - shut * shut * shut) * DOOR_SWING_DEGREES;
    }

    @Override
    public ChestRenderState createRenderState() {
        return vanilla.createRenderState();
    }

    @Override
    public void extractRenderState(
            ChestBlockEntity chest,
            ChestRenderState state,
            float partialTick,
            Vec3 camera,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumbling) {
        vanilla.extractRenderState(chest, state, partialTick, camera, crumbling);
    }

    @Override
    public void submit(
            ChestRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        Part part = Part.of(state.type);
        Collected drawn = isCrate(state.material) ? collect(part) : null;
        if (drawn == null) {
            vanilla.submit(state, pose, collector, camera);
            return;
        }
        float angle = doorAngle(state.open);
        pose.pushPose();
        turnToFacing(pose, state.facing);
        submitModel(drawn.body(), state, pose, collector);
        for (int i = 0; i < part.doors.size(); i++) {
            Door door = part.doors.get(i);
            submitDoor(drawn.doors().get(i), door.hingeX(), door.swing() * angle, state, pose, collector);
        }
        pose.popPose();
    }

    /**
     * The part's models as the last resource load baked them, or null before the first load, when vanilla's chest
     * stands in. One lookup per frame: the parts are collected again only when a load has replaced the body's model,
     * and a load replaces the doors' with it.
     */
    private @Nullable Collected collect(Part part) {
        ModelManager models = Minecraft.getInstance().getModelManager();
        BlockStateModel body = models.getModel(part.body);
        Collected held = collected.get(part);
        if (held != null && held.model() == body) {
            return held;
        }
        Collected fresh = body == null ? null : Collected.of(part, body, models);
        if (fresh != null) {
            collected.put(part, fresh);
        }
        return fresh;
    }

    /**
     * Turns the pose from the models' frame, facing north, to a chest facing {@code facing}, about the block's middle.
     */
    public static void turnToFacing(PoseStack pose, Direction facing) {
        pose.translate(0.5f, 0f, 0.5f);
        pose.rotateDegrees(Axis.YP, 180f - facing.toYRot());
        pose.translate(-0.5f, 0f, -0.5f);
    }

    /**
     * The body a chest of {@code type} draws, facing north. {@code CompanyFurnaceChestClientTest} turns each double
     * half by {@link #turnToFacing} and checks its open side faces its partner, the mapping the renderer uses.
     */
    // test-seam: the client test reads the renderer's own half mapping, which no game path exposes
    public static ExtraModelKey<BlockStateModel> bodyOf(ChestType type) {
        return Part.of(type).body;
    }

    /** A door: its model, its hinge in model units from the block's west side, and which way it swings (1 or -1). */
    private record Door(ExtraModelKey<BlockStateModel> model, float hingeX, float swing) {}

    /**
     * What one chest block draws, by its {@link ChestType}: a single crate with its twin doors, or a half of the double
     * crate with its long door. Facing north, the chest's left half is the west one, as {@code
     * ChestBlock.getConnectedDirection} puts its partner clockwise of its facing.
     */
    private enum Part {
        SINGLE(BODY, new Door(WEST_DOOR, WEST_HINGE_X, 1f), new Door(EAST_DOOR, EAST_HINGE_X, -1f)),
        LEFT(DOUBLE_WEST, new Door(LONG_WEST_DOOR, WEST_HINGE_X, 1f)),
        RIGHT(DOUBLE_EAST, new Door(LONG_EAST_DOOR, EAST_HINGE_X, -1f));

        private final ExtraModelKey<BlockStateModel> body;
        private final List<Door> doors;

        Part(ExtraModelKey<BlockStateModel> body, Door... doors) {
            this.body = body;
            this.doors = List.of(doors);
        }

        static Part of(ChestType type) {
            return switch (type) {
                case SINGLE -> SINGLE;
                case LEFT -> LEFT;
                case RIGHT -> RIGHT;
            };
        }
    }

    /** The plain chest draws as the crate; every other look that shares the chest's type stays vanilla's. */
    private static boolean isCrate(ChestMaterialType material) {
        return switch (material) {
            case REGULAR, CHRISTMAS -> true;
            case ENDER_CHEST, TRAPPED, COPPER_UNAFFECTED, COPPER_EXPOSED, COPPER_WEATHERED, COPPER_OXIDIZED -> false;
        };
    }

    /**
     * A part's body model and the parts of its body and doors, which stay the same until the next resource load
     * replaces the model.
     */
    private record Collected(
            BlockStateModel model, List<BlockStateModelPart> body, List<List<BlockStateModelPart>> doors) {
        /** The parts of {@code part}, or null while one of its door models is not loaded. */
        static @Nullable Collected of(Part part, BlockStateModel body, ModelManager models) {
            List<List<BlockStateModelPart>> doors = new ArrayList<>();
            for (Door door : part.doors) {
                BlockStateModel model = models.getModel(door.model());
                if (model == null) {
                    return null;
                }
                doors.add(parts(model));
            }
            return new Collected(body, parts(body), List.copyOf(doors));
        }

        private static List<BlockStateModelPart> parts(BlockStateModel model) {
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(PART_SEED), parts);
            return List.copyOf(parts);
        }
    }

    private static void submitDoor(
            List<BlockStateModelPart> door,
            float hingeX,
            float degrees,
            ChestRenderState state,
            PoseStack pose,
            SubmitNodeCollector collector) {
        pose.pushPose();
        pose.translate(hingeX, 0f, HINGE_Z);
        pose.rotateDegrees(Axis.YP, degrees);
        pose.translate(-hingeX, 0f, -HINGE_Z);
        submitModel(door, state, pose, collector);
        pose.popPose();
    }

    private static void submitModel(
            List<BlockStateModelPart> drawn, ChestRenderState state, PoseStack pose, SubmitNodeCollector collector) {
        collector.submitBlockModel(
                pose, Sheets.cutoutBlockItemSheet(), drawn, NO_TINTS, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        ModelFeatureRenderer.CrumblingOverlay crumbling = state.breakProgress;
        if (crumbling != null) {
            collector.submitBreakingBlockModel(pose, drawn, crumbling.progress(), false);
        }
    }
}
