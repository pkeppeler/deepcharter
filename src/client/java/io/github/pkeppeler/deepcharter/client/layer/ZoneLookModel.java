package io.github.pkeppeler.deepcharter.client.layer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LatticeLook;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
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
 * A block of layer 5 that looks as its zone does (#2563): the model of the {@link LatticeLook} at the block's place.
 * A blockstate names a model for each look that is not the home one:
 *
 * <pre>{@code
 * "": {"fabric:type": "deepcharter:zone_look", "home": [...], "geode_fields": [...], "switchboard": [...]}
 * }</pre>
 *
 * <p>What sits in the layer's rock (an ore, a find, buried scrap) has one blockstate and draws the rock's texture under
 * its own, so its model is dressed in the rock of each zone as it loads ({@link RockDress}). A place is all this reads,
 * never a block beside it.
 */
public final class ZoneLookModel implements BlockStateModel {
    private final BlockStateModel home;
    private final Map<LatticeLook, BlockStateModel> looks;

    private ZoneLookModel(BlockStateModel home, Map<LatticeLook, BlockStateModel> looks) {
        this.home = home;
        this.looks = looks;
    }

    static void init() {
        CustomUnbakedBlockStateModel.register(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "zone_look"), Unbaked.CODEC);
        ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake()
                .register(
                        (model, context) -> LatticeLook.sitsInRock(context.state()) && !(model instanceof ZoneLookModel)
                                ? inEachRock(model, context.baker())
                                : model));
    }

    private static ZoneLookModel inEachRock(BlockStateModel model, ModelBaker baker) {
        Map<LatticeLook, BlockStateModel> looks = new EnumMap<>(LatticeLook.class);
        for (LatticeLook look : LatticeLook.values()) {
            if (look != LatticeLook.HOME) {
                looks.put(look, new RockDress(model, look, baker));
            }
        }
        return new ZoneLookModel(model, looks);
    }

    /**
     * The model that {@code model} is drawn with where the layer looks as {@code look}; itself when it has one look.
     */
    public static BlockStateModel in(BlockStateModel model, LatticeLook look) {
        return model instanceof ZoneLookModel zones ? zones.in(look) : model;
    }

    private BlockStateModel in(LatticeLook look) {
        return Objects.requireNonNullElse(looks.get(look), home);
    }

    @Override
    public void emitQuads(
            QuadEmitter emitter,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            Predicate<@Nullable Direction> cullTest) {
        in(LatticeLook.of(state, pos)).emitQuads(emitter, level, pos, state, random, cullTest);
    }

    @Override
    public Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return in(LatticeLook.of(state, pos)).particleMaterial(level, pos, state);
    }

    @Override
    public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        home.collectParts(random, parts);
    }

    @Override
    public Material.Baked particleMaterial() {
        return home.particleMaterial();
    }

    @Override
    public int materialFlags() {
        int flags = home.materialFlags();
        for (BlockStateModel look : looks.values()) {
            flags |= look.materialFlags();
        }
        return flags;
    }

    /** The form a blockstate file has. A look that it leaves out is the home one. */
    record Unbaked(
            BlockStateModel.Unbaked home,
            Optional<BlockStateModel.Unbaked> geodeFields,
            Optional<BlockStateModel.Unbaked> switchboard)
            implements CustomUnbakedBlockStateModel {
        private static final Codec<BlockStateModel.Unbaked> MODEL = BlockStateModel.Unbaked.CODEC;
        static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        MODEL.fieldOf("home").forGetter(Unbaked::home),
                        MODEL.optionalFieldOf("geode_fields").forGetter(Unbaked::geodeFields),
                        MODEL.optionalFieldOf("switchboard").forGetter(Unbaked::switchboard))
                .apply(instance, Unbaked::new));

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            Map<LatticeLook, BlockStateModel> looks = new EnumMap<>(LatticeLook.class);
            geodeFields.ifPresent(model -> looks.put(LatticeLook.GEODE_FIELDS, model.bake(baker)));
            switchboard.ifPresent(model -> looks.put(LatticeLook.SWITCHBOARD, model.bake(baker)));
            return new ZoneLookModel(home.bake(baker), looks);
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            home.resolveDependencies(resolver);
            geodeFields.ifPresent(model -> model.resolveDependencies(resolver));
            switchboard.ifPresent(model -> model.resolveDependencies(resolver));
        }
    }
}
