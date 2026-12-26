package io.github.pkeppeler.deepcharter.client.surface;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.surface.CapLight;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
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
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * A parasol's stem in the light of its own cap (#1329): brightest right under the glowing gills, fading down the stem
 * to the cave's own dark, in the cap's cold colour. It is drawn, as the gills' glow is, so it is no light in the world:
 * it costs nothing to generate and shows in chunks that are already grown. Where the light in the world is brighter, a
 * lamp's or a glowcap's, that shows instead. A stem that holds no cap is drawn plain.
 */
final class CapLitModel implements BlockStateModel {
    /** A section is drawn with the one over it at hand and no more, so no cell looks further up than this. */
    private static final int MOST_REACH = 16;

    private static final int FULL = 15;
    /** The steps of the light map to a level of block light. */
    private static final int STEPS = 16;

    private final BlockStateModel look;
    private final int light;
    private final int reach;
    private final int cast;

    private CapLitModel(BlockStateModel look, int light, int reach, int cast) {
        this.look = look;
        this.light = light;
        this.reach = reach;
        this.cast = cast;
    }

    static void init() {
        CustomUnbakedBlockStateModel.register(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "cap_lit"), Unbaked.CODEC);
    }

    /**
     * The model as a blockstate names it: {@code look}, the stem's own model, {@code light}, the block light right
     * under the gills, {@code reach}, the rows it takes to fade to nothing, and {@code cast}, the colour it has where
     * it is whole.
     */
    record Unbaked(BlockStateModel.Unbaked look, int light, int reach, int cast)
            implements CustomUnbakedBlockStateModel, ModelDebugName {
        static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        BlockStateModel.Unbaked.CODEC.fieldOf("look").forGetter(Unbaked::look),
                        Codec.intRange(0, FULL).fieldOf("light").forGetter(Unbaked::light),
                        Codec.intRange(1, MOST_REACH).fieldOf("reach").forGetter(Unbaked::reach),
                        ExtraCodecs.STRING_RGB_COLOR.fieldOf("cast").forGetter(Unbaked::cast))
                .apply(instance, Unbaked::new));

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            return new CapLitModel(look.bake(baker), light, reach, ARGB.opaque(cast)); // colour-ok: the pack's colour
        }

        @Override
        public String debugName() {
            return "deepcharter:cap_lit";
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            look.resolveDependencies(resolver);
        }
    }

    @Override
    public void emitQuads(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            Predicate<@Nullable Direction> cullTest) {
        int rows = CapLight.rowsUnderGills(level, pos, reach);
        if (rows == 0) {
            look.emitQuads(emitter, level, pos, state, random, cullTest);
            return;
        }
        emitter.pushTransform(quad -> inCapLight(quad, rows));
        look.emitQuads(emitter, level, pos, state, random, cullTest);
        emitter.popTransform();
    }

    /** Lights each corner of a quad by its own height, so the light fades along the stem and not by the block. */
    private boolean inCapLight(MutableQuadView quad, int rows) {
        for (int corner = 0; corner < 4; corner++) {
            float share = Mth.clamp(1 - (rows - quad.y(corner)) / reach, 0f, 1f);
            int lit = LightCoordsUtil.smoothPack(Math.round(light * STEPS * share), 0);
            quad.lightmap(corner, LightCoordsUtil.max(quad.lightmap(corner), lit));
            int tint = ARGB.srgbLerp(share, -1, cast);
            quad.color(corner, ARGB.multiply(quad.color(corner), tint)); // colour-ok: the pack's colour, by the light
        }
        return true;
    }

    @Override
    public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        look.collectParts(random, parts);
    }

    @Override
    public Material.Baked particleMaterial() {
        return look.particleMaterial();
    }

    @Override
    public int materialFlags() {
        return look.materialFlags();
    }
}
