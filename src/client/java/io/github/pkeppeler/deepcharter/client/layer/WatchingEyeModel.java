package io.github.pkeppeler.deepcharter.client.layer;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.WatchingEyeBlock;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * An eye of the Watching Wall (#2813), drawn open or shut by the light that falls on it ({@link
 * WatchingEyeBlock#isOpen}), read as its section is meshed. The game meshes a section again when the light in it or at
 * its sides changes, so no eye ticks and none is sent. Its blockstate names both models:
 *
 * <pre>{@code
 * "facing=north,part=0": {"fabric:type": "deepcharter:watching_eye", "shut": {...}, "open": {...}}
 * }</pre>
 */
final class WatchingEyeModel implements BlockStateModel {
    private final BlockStateModel shut;
    private final BlockStateModel open;

    private WatchingEyeModel(BlockStateModel shut, BlockStateModel open) {
        this.shut = shut;
        this.open = open;
    }

    static void init() {
        CustomUnbakedBlockStateModel.register(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "watching_eye"), Unbaked.CODEC);
    }

    @Override
    public void emitQuads(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            Predicate<@Nullable Direction> cullTest) {
        (WatchingEyeBlock.isOpen(level, pos, state) ? open : shut)
                .emitQuads(emitter, level, pos, state, random, cullTest);
    }

    @Override
    public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        shut.collectParts(random, parts);
    }

    @Override
    public Material.Baked particleMaterial() {
        return shut.particleMaterial();
    }

    @Override
    public int materialFlags() {
        return shut.materialFlags() | open.materialFlags();
    }

    /** The form a blockstate file has. */
    record Unbaked(BlockStateModel.Unbaked shut, BlockStateModel.Unbaked open) implements CustomUnbakedBlockStateModel {
        static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        BlockStateModel.Unbaked.CODEC.fieldOf("shut").forGetter(Unbaked::shut),
                        BlockStateModel.Unbaked.CODEC.fieldOf("open").forGetter(Unbaked::open))
                .apply(instance, Unbaked::new));

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            return new WatchingEyeModel(shut.bake(baker), open.bake(baker));
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            shut.resolveDependencies(resolver);
            open.resolveDependencies(resolver);
        }
    }
}
