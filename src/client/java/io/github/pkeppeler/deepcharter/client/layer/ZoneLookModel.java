package io.github.pkeppeler.deepcharter.client.layer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ZoneLook;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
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
 * A block of layer 5 or 6 that looks as its zone does (#2563, #2717): the model of the {@link ZoneLook} at the block's place.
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
    private final Map<ZoneLook, BlockStateModel> looks;

    private ZoneLookModel(BlockStateModel home, Map<ZoneLook, BlockStateModel> looks) {
        this.home = home;
        this.looks = looks;
    }

    static void init() {
        CustomUnbakedBlockStateModel.register(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "zone_look"), Unbaked.CODEC);
        ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake()
                .register(
                        (model, context) -> model instanceof ZoneLookModel
                                ? model
                                : ZoneLook.sitsIn(context.state())
                                        .<BlockStateModel>map(layer -> inEachRock(model, layer, context.baker()))
                                        .orElse(model)));
    }

    private static ZoneLookModel inEachRock(BlockStateModel model, ZoneLook.Layer layer, ModelBaker baker) {
        Map<ZoneLook, BlockStateModel> looks = new EnumMap<>(ZoneLook.class);
        for (ZoneLook look : layer.zones()) {
            if (look != layer.home()) {
                looks.put(look, new RockDress(model, layer.rock(), look, baker));
            }
        }
        return new ZoneLookModel(model, looks);
    }

    /**
     * The model that {@code model} is drawn with where the layer looks as {@code look}; itself when it has one look.
     */
    public static BlockStateModel in(BlockStateModel model, ZoneLook look) {
        return model instanceof ZoneLookModel zones ? zones.in(look) : model;
    }

    private BlockStateModel in(ZoneLook look) {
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
        in(ZoneLook.of(state, pos)).emitQuads(emitter, level, pos, state, random, cullTest);
    }

    @Override
    public Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return in(ZoneLook.of(state, pos)).particleMaterial(level, pos, state);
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
    record Unbaked(BlockStateModel.Unbaked home, Map<ZoneLook, BlockStateModel.Unbaked> looks)
            implements CustomUnbakedBlockStateModel {
        private static final Codec<BlockStateModel.Unbaked> MODEL = BlockStateModel.Unbaked.CODEC;
        static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        MODEL.fieldOf("home").forGetter(Unbaked::home),
                        look(ZoneLook.GEODE_FIELDS),
                        look(ZoneLook.SWITCHBOARD),
                        look(ZoneLook.CINDER_CRUST),
                        look(ZoneLook.CHECKPOINT))
                .apply(instance, Unbaked::of));

        private static RecordCodecBuilder<Unbaked, Optional<BlockStateModel.Unbaked>> look(ZoneLook look) {
            return MODEL.optionalFieldOf(look.name().toLowerCase(Locale.ROOT))
                    .forGetter(model -> Optional.ofNullable(model.looks.get(look)));
        }

        private static Unbaked of(
                BlockStateModel.Unbaked home,
                Optional<BlockStateModel.Unbaked> geodeFields,
                Optional<BlockStateModel.Unbaked> switchboard,
                Optional<BlockStateModel.Unbaked> cinderCrust,
                Optional<BlockStateModel.Unbaked> checkpoint) {
            Map<ZoneLook, BlockStateModel.Unbaked> looks = new EnumMap<>(ZoneLook.class);
            geodeFields.ifPresent(model -> looks.put(ZoneLook.GEODE_FIELDS, model));
            switchboard.ifPresent(model -> looks.put(ZoneLook.SWITCHBOARD, model));
            cinderCrust.ifPresent(model -> looks.put(ZoneLook.CINDER_CRUST, model));
            checkpoint.ifPresent(model -> looks.put(ZoneLook.CHECKPOINT, model));
            return new Unbaked(home, looks);
        }

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            Map<ZoneLook, BlockStateModel> baked = new EnumMap<>(ZoneLook.class);
            looks.forEach((look, model) -> baked.put(look, model.bake(baker)));
            return new ZoneLookModel(home.bake(baker), baked);
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            home.resolveDependencies(resolver);
            looks.values().forEach(model -> model.resolveDependencies(resolver));
        }
    }
}
