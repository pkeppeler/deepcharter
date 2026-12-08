package io.github.pkeppeler.deepcharter.client.colony;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * Draws the vanilla chests as the Company supply crate (#1421, ADR 0134): a framed freight crate whose twin doors swing
 * out on hinges at its front corners as the chest opens, with cargo inside. Vanilla draws the chest's lid by code, so
 * the crate needs a renderer of its own; it draws three block models (the body and each door) that the mod's resource
 * pack holds, so the art is ordinary model JSON and the chest item draws the same models.
 *
 * <p>Each chest draws a look of the crate ({@link Look}): the plain chest (and its Christmas look) the crate, the
 * trapped chest the crate with a red hazard band (#1836), and each copper chest a copper-banded crate of its weathering
 * stage (#1843; a waxed chest draws its stage). The trapped chest has a block entity type of its own, so the renderer
 * is registered for both types; only the ender chest, whose type the crate does not take, stays vanilla's.
 *
 * <p>A double chest is one crate two blocks long (#1842). Each half draws its own half of it, a body open at the join
 * and one long door hinged at its outer corner, so the two doors meet in the middle. A half is culled, lit and cracked
 * as a block of its own, as vanilla's halves are; vanilla's extraction already gives both halves the pair's openness
 * and brightness, so the crate opens and lights as one.
 */
public final class SupplyCrateRenderer implements BlockEntityRenderer<ChestBlockEntity, ChestRenderState> {
    /** How far a door swings out when the chest is fully open, in degrees: a little past square to the front. */
    static final float DOOR_SWING_DEGREES = 105f;
    /** The doors' hinges, in model units from the block's north west corner: its front corners, at the door's front. */
    private static final float WEST_HINGE_X = 3f / 16f;

    private static final float EAST_HINGE_X = 13f / 16f;
    private static final float HINGE_Z = 1.5f / 16f;
    private static final long PART_SEED = 42L;
    private static final int[] NO_TINTS = new int[0];

    private final ChestRenderer<ChestBlockEntity> vanilla;
    /** Whether this renderer draws the trapped chest's type, whose every chest is trapped, the Christmas look too. */
    private final boolean trapped;
    /** Each look's parts' models, collected once per resource load: a load bakes new models, which collect afresh. */
    private final Map<Look, Map<Part, Collected>> collected = new EnumMap<>(Look.class);

    private SupplyCrateRenderer(BlockEntityRendererProvider.Context context, boolean trapped) {
        this.vanilla = new ChestRenderer<>(context);
        this.trapped = trapped;
    }

    /** The renderer of the chest's block entity type, which the plain and the copper chests share. */
    static SupplyCrateRenderer chest(BlockEntityRendererProvider.Context context) {
        return new SupplyCrateRenderer(context, false);
    }

    /** The renderer of the trapped chest's block entity type. */
    static SupplyCrateRenderer trappedChest(BlockEntityRendererProvider.Context context) {
        return new SupplyCrateRenderer(context, true);
    }

    /** Loads every look's models, which no blockstate names, into the model manager. */
    static void registerModels() {
        ModelLoadingPlugin.register(plugin -> {
            for (Look look : Look.values()) {
                look.models.forEach((suffix, key) ->
                        plugin.addModel(key, SimpleUnbakedExtraModel.blockStateModel(model(look.model + suffix))));
            }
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
        Look look = lookOf(state.material);
        Collected drawn = look == null ? null : collect(look, part);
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
    private @Nullable Collected collect(Look look, Part part) {
        ModelManager models = Minecraft.getInstance().getModelManager();
        BlockStateModel body = models.getModel(look.key(part.body));
        Map<Part, Collected> held = collected.computeIfAbsent(look, _ -> new EnumMap<>(Part.class));
        Collected last = held.get(part);
        if (last != null && last.model() == body) {
            return last;
        }
        Collected fresh = body == null ? null : Collected.of(look, part, body, models);
        if (fresh != null) {
            held.put(part, fresh);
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
     * The body a chest of {@code look} and {@code type} draws, facing north. {@code CompanyFurnaceChestClientTest}
     * turns each double half by {@link #turnToFacing} and checks its open side faces its partner, the mapping the
     * renderer uses, and that each look's body draws its own art.
     */
    // test-seam: the client test reads the renderer's own look and half mapping, which no game path exposes
    public static ExtraModelKey<BlockStateModel> bodyOf(Look look, ChestType type) {
        return look.key(Part.of(type).body);
    }

    /**
     * The look a chest of {@code material} draws through this renderer, or null for vanilla's chest. The trapped
     * chest's type draws the hazard band whatever its material, so a trapped chest at Christmas still shows it is one.
     */
    public @Nullable Look lookOf(ChestMaterialType material) {
        if (trapped) {
            return Look.TRAPPED;
        }
        return switch (material) {
            case REGULAR, CHRISTMAS -> Look.CRATE;
            case TRAPPED -> Look.TRAPPED;
            case COPPER_UNAFFECTED -> Look.COPPER;
            case COPPER_EXPOSED -> Look.EXPOSED_COPPER;
            case COPPER_WEATHERED -> Look.WEATHERED_COPPER;
            case COPPER_OXIDIZED -> Look.OXIDIZED_COPPER;
            case ENDER_CHEST -> null;
        };
    }

    /**
     * A look of the crate: the model name its parts share ({@code supply_crate}, {@code trapped_crate_door_west}). Each
     * look's models are children of the supply crate's, giving its own textures, so the shape stays one.
     */
    public enum Look {
        CRATE("supply_crate"),
        TRAPPED("trapped_crate"),
        COPPER("copper_crate"),
        EXPOSED_COPPER("exposed_copper_crate"),
        WEATHERED_COPPER("weathered_copper_crate"),
        OXIDIZED_COPPER("oxidized_copper_crate");

        private final String model;
        /** Each part's model, by its name's suffix after the look's own. */
        private final Map<String, ExtraModelKey<BlockStateModel>> models;

        Look(String model) {
            this.model = model;
            Map<String, ExtraModelKey<BlockStateModel>> keys = new HashMap<>();
            for (Part part : Part.values()) {
                keys.put(part.body, ExtraModelKey.create(() -> model + part.body));
                for (Door door : part.doors) {
                    keys.put(door.model(), ExtraModelKey.create(() -> model + door.model()));
                }
            }
            this.models = Map.copyOf(keys);
        }

        private ExtraModelKey<BlockStateModel> key(String suffix) {
            return Objects.requireNonNull(models.get(suffix), () -> model + " has no part " + suffix);
        }
    }

    /**
     * A door: its model's suffix, its hinge in model units from the block's west side, and which way it swings (1 or
     * -1).
     */
    private record Door(String model, float hingeX, float swing) {}

    /**
     * What one chest block draws, by its {@link ChestType}: a single crate with its twin doors, or a half of the double
     * crate with its long door. Facing north, the chest's left half is the west one, as {@code
     * ChestBlock.getConnectedDirection} puts its partner clockwise of its facing.
     */
    private enum Part {
        SINGLE("", new Door("_door_west", WEST_HINGE_X, 1f), new Door("_door_east", EAST_HINGE_X, -1f)),
        LEFT("_double_west", new Door("_door_long_west", WEST_HINGE_X, 1f)),
        RIGHT("_double_east", new Door("_door_long_east", EAST_HINGE_X, -1f));

        /** The body's model suffix; the double crate's halves face north, the west the chest's left half. */
        private final String body;

        private final List<Door> doors;

        Part(String body, Door... doors) {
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

    /**
     * A part's body model and the parts of its body and doors, which stay the same until the next resource load
     * replaces the model.
     */
    private record Collected(
            BlockStateModel model, List<BlockStateModelPart> body, List<List<BlockStateModelPart>> doors) {
        /** The parts of {@code part} in {@code look}, or null while one of its door models is not loaded. */
        static @Nullable Collected of(Look look, Part part, BlockStateModel body, ModelManager models) {
            List<List<BlockStateModelPart>> doors = new ArrayList<>();
            for (Door door : part.doors) {
                BlockStateModel model = models.getModel(look.key(door.model()));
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
