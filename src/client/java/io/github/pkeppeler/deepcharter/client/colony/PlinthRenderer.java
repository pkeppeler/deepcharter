package io.github.pkeppeler.deepcharter.client.colony;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.PlinthLook;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthBlockEntity;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Draws a find set's plinth (#1878): the trophy that grows on top as finds are placed, one model per find, so it is one
 * build that cannot be broken apart, and the plaque on the front. Until the set is whole the plaque reads its count ("4
 * OF 6") and "???", and nothing hints at what the build will be beyond the parts already on it; once whole it reads the
 * set's name. The moment a set completes, the build moves for {@link FindSetTuning#momentTicks}: the rig's crank turns
 * and its rod spins, the bell swings on the headframe, the skull's jaw settles shut.
 *
 * <p>The part models are made by {@code tools/find_set_models.py} in plinth space: the plinth's top at y = -16 and its
 * middle at x = z = 8, facing north. They are drawn two blocks above the plinth's corner, turned to the plinth's
 * facing, and the fossils each shifted along the build by their block in {@link #OFFSETS}.
 */
public final class PlinthRenderer implements BlockEntityRenderer<PlinthBlockEntity, PlinthRenderer.State> {
    private static final Map<Find, ExtraModelKey<BlockStateModel>> PARTS = new EnumMap<>(Find.class);
    private static final ExtraModelKey<BlockStateModel> JAW = ExtraModelKey.create(() -> "find set fossil_jaw");

    /** How far along the build, in blocks, each fossil lies: tail to skull, five blocks or so. */
    private static final Map<Find, Float> OFFSETS = Map.of(
            Find.FOSSIL_TAIL, -2f,
            Find.FOSSIL_HIND_LIMB, -1f,
            Find.FOSSIL_RIBCAGE, 0f,
            Find.FOSSIL_FORELIMB, 1f,
            Find.FOSSIL_NECK, 1f,
            Find.FOSSIL_SKULL, 1f);

    /** Pivots, in model pixels, of what the moment moves. */
    private static final Vec3 CRANK_HUB = new Vec3(11.5, 3, 8);

    private static final Vec3 ROD_AXIS = new Vec3(8, 0, 8);
    private static final Vec3 BELL_PIVOT = new Vec3(8, 26, 8);
    private static final Vec3 JAW_HINGE = new Vec3(18, 8, 8);
    /** How far the moment turns or swings each part, in degrees. */
    private static final float CRANK_TURN = 720f;

    private static final float BELL_SWING = 28f;
    private static final float JAW_OPEN = 22f;
    /** The plaque's two lines, in blocks above the plinth's foot, and just in front of its face. */
    private static final float TOP_LINE = 0.62f;

    private static final float BOTTOM_LINE = 0.38f;
    private static final float FACE = -0.002f;
    private static final long PART_SEED = 42L;
    private static final int[] NO_TINTS = new int[0];

    static {
        for (Find find : Find.values()) {
            PARTS.put(find, ExtraModelKey.create(() -> "find set " + find.id()));
        }
    }

    /** What the renderer draws, read from the block entity each frame. */
    public static final class State extends BlockEntityRenderState {
        @Nullable
        FindKind kind;

        Set<Find> placed = EnumSet.noneOf(Find.class);
        /** 0 at the moment's start, 1 at its end and after; -1 for a set not whole. */
        float moment = -1f;

        Direction facing = Direction.NORTH;
    }

    /** Each model's parts, collected once; a resource load bakes new models, so the old ones are let go. */
    private final IdentityHashMap<BlockStateModel, List<BlockStateModelPart>> collected = new IdentityHashMap<>();

    public PlinthRenderer(BlockEntityRendererProvider.Context context) {}

    /** Loads the part models, which no blockstate names, into the model manager. */
    static void registerModels() {
        ModelLoadingPlugin.register(plugin -> {
            PARTS.forEach(
                    (find, key) -> plugin.addModel(key, SimpleUnbakedExtraModel.blockStateModel(model(find.id()))));
            plugin.addModel(JAW, SimpleUnbakedExtraModel.blockStateModel(model("fossil_jaw")));
        });
    }

    private static Identifier model(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "block/find_set/" + name);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(
            PlinthBlockEntity plinth,
            State state,
            float partialTick,
            Vec3 camera,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumbling) {
        BlockEntityRenderState.extractBase(plinth, state, crumbling);
        state.kind = plinth.kind().orElse(null);
        state.placed = plinth.placed();
        state.facing = plinth.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        long at = plinth.completedAt();
        if (plinth.complete() && at != PlinthBlockEntity.NEVER && plinth.getLevel() != null) {
            float age = plinth.getLevel().getGameTime() - at + partialTick;
            state.moment = Mth.clamp(age / FindSetTuning.DEFAULT.momentTicks(), 0f, 1f);
        } else {
            state.moment = -1f;
        }
    }

    @Override
    public boolean shouldRenderOffScreen() {
        // The build reaches blocks beyond the plinth's own, which the plinth's box alone would cull.
        return true;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        // The models face north; a plinth facing another way turns about the block's middle.
        pose.rotateDegrees(Axis.YP, 180f - state.facing.toYRot());
        pose.translate(-0.5f, 0f, -0.5f);
        plaque(state, pose, collector);
        for (Find find : state.placed) {
            part(state, find, pose, collector);
        }
        if (state.placed.contains(Find.FOSSIL_SKULL)) {
            part(state, null, pose, collector);
        }
        pose.popPose();
    }

    /** One placed find's part, or the jaw for {@code null}, moved by the moment where it is one that moves. */
    private void part(State state, @Nullable Find find, PoseStack pose, SubmitNodeCollector collector) {
        ExtraModelKey<BlockStateModel> key = find == null
                ? JAW
                : Objects.requireNonNull(PARTS.get(find), () -> "every find has a part model; " + find + " has none");
        BlockStateModel model = Minecraft.getInstance().getModelManager().getModel(key);
        // Null only before the first resource load.
        if (model == null) {
            return;
        }
        float moving = state.moment < 0f ? 1f : state.moment;
        pose.pushPose();
        pose.translate(OFFSETS.getOrDefault(find == null ? Find.FOSSIL_SKULL : find, 0f), 2f, 0f);
        if (find == null) {
            float shut = 1f - (1f - moving) * (1f - moving);
            turn(pose, JAW_HINGE, Axis.ZP, JAW_OPEN * (1f - shut));
        } else if (moving < 1f) {
            switch (find) {
                case CRANK_WHEEL -> turn(pose, CRANK_HUB, Axis.XP, CRANK_TURN * easeOut(moving));
                case DRILL_ROD, STAR_BIT -> turn(pose, ROD_AXIS, Axis.YP, CRANK_TURN * easeOut(moving));
                case PIT_BELL ->
                    turn(pose, BELL_PIVOT, Axis.XP, BELL_SWING * (1f - moving) * Mth.sin(moving * Mth.TWO_PI * 3f));
                case TRIPOD_LEGS,
                        CLAIM_LANTERN,
                        CLAIM_STAKE,
                        HEADFRAME_LEG,
                        HEADFRAME_BRACE,
                        WINDING_WHEEL,
                        CABLE_DRUM,
                        COLONY_NAMEPLATE,
                        FOSSIL_SKULL,
                        FOSSIL_NECK,
                        FOSSIL_RIBCAGE,
                        FOSSIL_FORELIMB,
                        FOSSIL_HIND_LIMB,
                        FOSSIL_TAIL -> {}
            }
        }
        if (!collected.containsKey(model) && collected.size() > Find.values().length) {
            collected.clear();
        }
        collector.submitBlockModel(
                pose,
                Sheets.cutoutBlockItemSheet(),
                collected.computeIfAbsent(model, PlinthRenderer::partsOf),
                NO_TINTS,
                state.lightCoords,
                OverlayTexture.NO_OVERLAY,
                0);
        pose.popPose();
    }

    private static List<BlockStateModelPart> partsOf(BlockStateModel model) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(PART_SEED), parts);
        return List.copyOf(parts);
    }

    /** Turns the pose {@code degrees} about {@code axis} through {@code pivot}, given in model pixels. */
    private static void turn(PoseStack pose, Vec3 pivot, Axis axis, float degrees) {
        float x = (float) pivot.x / 16f;
        float y = (float) pivot.y / 16f;
        float z = (float) pivot.z / 16f;
        pose.translate(x, y, z);
        pose.rotateDegrees(axis, degrees);
        pose.translate(-x, -y, -z);
    }

    private static float easeOut(float t) {
        float left = 1f - t;
        return 1f - left * left * left;
    }

    /** The plaque: the count and "???" while the set grows, its name once whole. */
    private static void plaque(State state, PoseStack pose, SubmitNodeCollector collector) {
        PlinthLook look = PlinthLook.current();
        List<Component> lines = new ArrayList<>();
        int color;
        if (state.kind != null && state.moment >= 0f) {
            lines.add(Component.translatable("deepcharter.find_set.plaque." + state.kind.id()));
            color = look.wholeColor();
        } else {
            lines.add(Component.translatable("deepcharter.find_set.plaque"));
            int total = state.kind == null
                    ? Find.of(FindKind.CLAIM_TOOLS).size()
                    : Find.of(state.kind).size();
            lines.add(Component.translatable("deepcharter.find_set.count", state.placed.size(), total));
            color = look.countColor();
        }
        Font font = Minecraft.getInstance().font;
        float scale = (float) look.textScale();
        for (int i = 0; i < lines.size(); i++) {
            float y = lines.size() == 1 ? (TOP_LINE + BOTTOM_LINE) / 2f : i == 0 ? TOP_LINE : BOTTOM_LINE;
            pose.pushPose();
            pose.translate(0.5f, y, FACE);
            pose.rotateDegrees(Axis.YP, 180f);
            pose.scale(scale, -scale, scale);
            var text = lines.get(i).getVisualOrderText();
            collector.submitText(
                    pose,
                    -font.width(text) / 2f,
                    -font.lineHeight / 2f,
                    text,
                    false,
                    Font.DisplayMode.POLYGON_OFFSET,
                    state.lightCoords,
                    color,
                    0,
                    0);
            pose.popPose();
        }
    }
}
