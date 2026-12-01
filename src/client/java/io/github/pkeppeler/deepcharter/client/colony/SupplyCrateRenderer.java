package io.github.pkeppeler.deepcharter.client.colony;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayList;
import java.util.List;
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
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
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
 * Each half of a double chest is drawn as a whole crate, so a double chest reads as two crates side by side.
 */
public final class SupplyCrateRenderer implements BlockEntityRenderer<ChestBlockEntity, ChestRenderState> {
    static final ExtraModelKey<BlockStateModel> BODY = ExtraModelKey.create(() -> "supply crate body");
    static final ExtraModelKey<BlockStateModel> WEST_DOOR = ExtraModelKey.create(() -> "supply crate west door");
    static final ExtraModelKey<BlockStateModel> EAST_DOOR = ExtraModelKey.create(() -> "supply crate east door");
    /** How far a door swings out when the chest is fully open, in degrees: a little past square to the front. */
    static final float DOOR_SWING_DEGREES = 105f;
    /** The doors' hinges, in model units from the block's north west corner: its front corners, at the door's front. */
    private static final float WEST_HINGE_X = 3f / 16f;

    private static final float EAST_HINGE_X = 13f / 16f;
    private static final float HINGE_Z = 1.5f / 16f;
    private static final long PART_SEED = 42L;
    private static final int[] NO_TINTS = new int[0];

    private final ChestRenderer<ChestBlockEntity> vanilla;
    /** Each model's parts, collected once per resource load: a load bakes new models, which collect afresh. */
    private @Nullable Collected body;

    private @Nullable Collected westDoor;
    private @Nullable Collected eastDoor;

    public SupplyCrateRenderer(BlockEntityRendererProvider.Context context) {
        this.vanilla = new ChestRenderer<>(context);
    }

    /** Loads the crate's three models, which no blockstate names, into the model manager. */
    static void registerModels() {
        ModelLoadingPlugin.register(plugin -> {
            plugin.addModel(BODY, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate")));
            plugin.addModel(WEST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_west")));
            plugin.addModel(EAST_DOOR, SimpleUnbakedExtraModel.blockStateModel(model("supply_crate_door_east")));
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
        ModelManager models = Minecraft.getInstance().getModelManager();
        BlockStateModel bodyModel = models.getModel(BODY);
        BlockStateModel westModel = models.getModel(WEST_DOOR);
        BlockStateModel eastModel = models.getModel(EAST_DOOR);
        // The models are null only before the first resource load; vanilla's chest stands in until then.
        if (!isCrate(state.material) || bodyModel == null || westModel == null || eastModel == null) {
            vanilla.submit(state, pose, collector, camera);
            return;
        }
        Collected drawnBody = Collected.of(body, bodyModel);
        Collected drawnWest = Collected.of(westDoor, westModel);
        Collected drawnEast = Collected.of(eastDoor, eastModel);
        body = drawnBody;
        westDoor = drawnWest;
        eastDoor = drawnEast;
        float angle = doorAngle(state.open);
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        // The models face north; a chest facing another way turns about the block's middle.
        pose.rotateDegrees(Axis.YP, 180f - state.facing.toYRot());
        pose.translate(-0.5f, 0f, -0.5f);
        submitModel(drawnBody.parts(), state, pose, collector);
        submitDoor(drawnWest.parts(), WEST_HINGE_X, angle, state, pose, collector);
        submitDoor(drawnEast.parts(), EAST_HINGE_X, -angle, state, pose, collector);
        pose.popPose();
    }

    /** The plain chest draws as the crate; every other look that shares the chest's type stays vanilla's. */
    private static boolean isCrate(ChestMaterialType material) {
        return switch (material) {
            case REGULAR, CHRISTMAS -> true;
            case ENDER_CHEST, TRAPPED, COPPER_UNAFFECTED, COPPER_EXPOSED, COPPER_WEATHERED, COPPER_OXIDIZED -> false;
        };
    }

    /** A baked model and its parts, which stay the same until the next resource load replaces the model. */
    private record Collected(BlockStateModel model, List<BlockStateModelPart> parts) {
        /** The parts held for {@code model}, collected anew when the model is not the one held. */
        static Collected of(@Nullable Collected held, BlockStateModel model) {
            if (held != null && held.model() == model) {
                return held;
            }
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(PART_SEED), parts);
            return new Collected(model, List.copyOf(parts));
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
